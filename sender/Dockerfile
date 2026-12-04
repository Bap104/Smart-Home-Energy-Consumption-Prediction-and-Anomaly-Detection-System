FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build
COPY common-lib ./common-lib
RUN mvn -B -f common-lib/pom.xml install -DskipTests
COPY sender/pom.xml ./sender/pom.xml
RUN mvn -B -f sender/pom.xml dependency:go-offline
COPY sender/src ./sender/src
RUN mvn -B -f sender/pom.xml package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /build/sender/target/sender-2.0.0.jar /app/sender.jar
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/sender.jar"]
