#!/bin/sh
# 로컬에 Java 가 없어 Docker 안에서 빌드·테스트한다. 이미 받아 둔 Gradle 배포판이 있으면 쓰고, 없으면 Gradle 이미지를 쓴다.
cd "$(dirname "$0")" || exit 1
dist="$HOME/.gradle/wrapper/dists/gradle-8.14.4-bin"
if [ -d "$dist" ]; then
  exec docker run --rm \
    -v "$PWD":/work \
    -v koknote-gradle:/gradle-home \
    -v "$dist":/gradle-dist:ro \
    -e GRADLE_USER_HOME=/gradle-home \
    -w /work eclipse-temurin:21-jdk \
    sh -c '/gradle-dist/*/gradle-8.14.4/bin/gradle --no-daemon "$@"' gradle "${@:-build}"
fi
exec docker run --rm -u root \
  -v "$PWD":/work \
  -v koknote-gradle:/gradle-home \
  -e GRADLE_USER_HOME=/gradle-home \
  -w /work gradle:8.14.4-jdk21 \
  gradle --no-daemon "${@:-build}"
