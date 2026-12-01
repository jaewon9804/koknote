package com.koknote.upload;

import com.koknote.KoknoteException;
import com.koknote.KoknoteProperties;
import com.koknote.library.FileKind;
import com.koknote.library.FileStatus;
import com.koknote.library.Folder;
import com.koknote.library.FolderRepository;
import com.koknote.library.SourceFile;
import com.koknote.library.SourceFileRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class UploadService {

    /** uploadUrl 은 파일을 PUT 으로 보내는 주소, pageUrl 은 사람이 브라우저로 열어 파일을 올리는 화면이다. */
    public record Upload(Long fileId, String fileName, String uploadUrl, String pageUrl, Instant expiresAt,
                         String command) {
    }

    private final FolderRepository folders;
    private final SourceFileRepository files;
    private final UploadTicketRepository tickets;
    private final TransactionTemplate transaction;
    private final KoknoteProperties properties;
    private final SecureRandom random = new SecureRandom();

    public UploadService(FolderRepository folders, SourceFileRepository files, UploadTicketRepository tickets,
                         TransactionTemplate transaction, KoknoteProperties properties) {
        this.folders = folders;
        this.files = files;
        this.tickets = tickets;
        this.transaction = transaction;
        this.properties = properties;
    }

    public Upload create(Long folderId, String fileName) {
        String name = baseName(fileName);
        FileKind kind = FileKind.of(extension(name));
        if (kind == null) {
            throw KoknoteException.badRequest("지원하지 않는 형식입니다. 가능한 형식: " + FileKind.supported());
        }
        return transaction.execute(status -> {
            Folder folder = folders.findById(folderId)
                    .orElseThrow(() -> KoknoteException.notFound("없는 폴더 ID: " + folderId));
            checkDailyLimit(kind);
            SourceFile file = files.save(new SourceFile(folder, name, kind));
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            Instant expiresAt = Instant.now().plus(properties.uploadTtl());
            tickets.save(new UploadTicket(hash(token), file.getId(), expiresAt));
            String url = properties.publicUrl() + "/api/uploads/" + token;
            String page = properties.webUrl() + "/#/upload/" + token;
            return new Upload(file.getId(), name, url, page, expiresAt,
                    "curl -sS --fail-with-body -T '<로컬 파일 경로>' '" + url + "'");
        });
    }

    /** 파일을 받아 저장하고 처리 대기 상태로 만든다. 받다가 실패하면 같은 주소로 다시 보낼 수 있다. */
    public Long receive(String token, InputStream body) {
        String tokenHash = hash(token);
        SourceFile file = transaction.execute(status -> {
            if (tickets.claim(tokenHash, Instant.now()) != 1) {
                throw new KoknoteException(HttpStatus.GONE, "만료됐거나 이미 사용한 업로드 주소입니다. 새로 만드세요.");
            }
            return files.findById(tickets.findById(tokenHash).orElseThrow().getFileId()).orElseThrow();
        });
        try {
            Path stored = store(file, body);
            boolean kept = transaction.execute(status -> files.lockById(file.getId())
                    .map(found -> {
                        found.uploaded(stored.toString());
                        return true;
                    })
                    .orElse(false));
            if (!kept) {
                discard(stored);
                throw new KoknoteException(HttpStatus.GONE, "올리는 중에 삭제한 파일입니다.");
            }
            return file.getId();
        } catch (RuntimeException error) {
            transaction.executeWithoutResult(status -> tickets.release(tokenHash));
            throw error;
        }
    }

    private Path store(SourceFile file, InputStream body) {
        String extension = extension(file.getName());
        try {
            Path directory = properties.storageDir().toAbsolutePath();
            Files.createDirectories(directory);
            Path part = Files.createTempFile(directory, "receiving-", ".part");
            try {
                copyWithLimit(body, part, file.getKind().maxBytes());
                if (!FileSignature.matches(part, extension)) {
                    throw KoknoteException.badRequest("파일 내용이 ." + extension + " 형식이 아닙니다.");
                }
                // 저장 이름은 서버가 정한다. 사용자가 보낸 이름은 경로에 쓰지 않는다.
                Path target = directory.resolve(file.getId() + "." + extension);
                return Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(part);
            }
        } catch (IOException error) {
            throw new KoknoteException(HttpStatus.INTERNAL_SERVER_ERROR, "파일을 저장하지 못했습니다.");
        }
    }

    private static void discard(Path stored) {
        try {
            Files.deleteIfExists(stored);
        } catch (IOException error) {
            throw new KoknoteException(HttpStatus.INTERNAL_SERVER_ERROR, "삭제한 파일의 원본을 지우지 못했습니다.");
        }
    }

    private void copyWithLimit(InputStream body, Path target, long limit) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        try (OutputStream output = Files.newOutputStream(target)) {
            for (int read = body.read(buffer); read >= 0; read = body.read(buffer)) {
                total += read;
                if (total > limit) {
                    throw new KoknoteException(HttpStatus.PAYLOAD_TOO_LARGE,
                            "파일이 너무 큽니다. 최대 " + limit / 1024 / 1024 + "MB 입니다.");
                }
                output.write(buffer, 0, read);
            }
        }
        if (total == 0) {
            throw KoknoteException.badRequest("빈 파일입니다.");
        }
    }

    /** 전사는 비용이 들어 하루에 올릴 수 있는 녹음 수를 제한한다. */
    private void checkDailyLimit(FileKind kind) {
        if (kind != FileKind.RECORDING) {
            return;
        }
        long today = files.countByKindAndCreatedAtAfterAndStatusNot(
                kind, Instant.now().minus(1, ChronoUnit.DAYS), FileStatus.WAITING_UPLOAD);
        if (today >= properties.dailyRecordingLimit()) {
            throw new KoknoteException(HttpStatus.TOO_MANY_REQUESTS,
                    "하루에 올릴 수 있는 녹음은 " + properties.dailyRecordingLimit() + "개입니다.");
        }
    }

    private static String baseName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw KoknoteException.badRequest("파일 이름을 입력하세요.");
        }
        String name = fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty() || name.length() > 200) {
            throw KoknoteException.badRequest("파일 이름은 1~200자여야 합니다.");
        }
        return name;
    }

    private static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
