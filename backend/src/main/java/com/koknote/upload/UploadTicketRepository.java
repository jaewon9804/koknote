package com.koknote.upload;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface UploadTicketRepository extends JpaRepository<UploadTicket, String> {

    void deleteByFileId(Long fileId);

    /** 쓸 수 있는 티켓을 사용 처리한다. 1 이 아니면 쓸 수 없는 주소다. */
    @Modifying(clearAutomatically = true)
    @Query("update UploadTicket t set t.used = true where t.tokenHash = ?1 and t.used = false and t.expiresAt > ?2")
    int claim(String tokenHash, Instant now);

    @Modifying(clearAutomatically = true)
    @Query("update UploadTicket t set t.used = false where t.tokenHash = ?1")
    void release(String tokenHash);
}
