FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build
COPY common-lib ./common-lib
RUN mvn -B -f common-lib/pom.xml install -DskipTests
COPY aggregator/pom.xml ./aggregator/pom.xml
RUN mvn -B -f aggregator/pom.xml dependency:go-offline
COPY aggregator/src ./aggregator/src
RUN mvn -B -f aggregator/pom.xml package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /build/aggregator/target/aggregator-2.0.0.jar /app/aggregator.jar
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/aggregator.jar"]
