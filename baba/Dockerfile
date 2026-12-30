FROM maven:3.10.0-eclipse-temurin-17-noble AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN mvn -B -ntp clean package -DskipTests \
    && set -- target/*.jar \
    && if [ ! -f "$1" ]; then \
         echo >&2 'Expected exactly one built JAR in target/, found 0'; \
         exit 1; \
       elif [ "$#" -ne 1 ]; then \
         echo >&2 "Expected exactly one built JAR in target/, found $#"; \
         exit 1; \
       fi \
    && cp "$1" /build/app.jar \
    && jar --create --file /build/backup-crypto.jar \
         -C target/classes com/baba/backup/BackupCrypto.class \
         -C target/classes 'com/baba/backup/BackupCrypto$EncryptingOutput.class' \
         -C target/classes 'com/baba/backup/BackupCrypto$DecryptingInput.class'

FROM eclipse-temurin:17-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl mysql-client passwd \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
RUN groupadd --gid 10001 baba \
    && useradd --uid 10001 --gid 10001 --home-dir /app --no-create-home --shell /usr/sbin/nologin baba \
    && mkdir -p /app/uploads/transactions /app/backups \
    && chown -R 10001:10001 /app
COPY --from=build --chown=10001:10001 /build/app.jar /app/app.jar
COPY --from=build --chown=10001:10001 /build/backup-crypto.jar /app/backup-crypto.jar
USER 10001:10001
ENV MYSQLDUMP_PATH=/usr/bin/mysqldump
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
