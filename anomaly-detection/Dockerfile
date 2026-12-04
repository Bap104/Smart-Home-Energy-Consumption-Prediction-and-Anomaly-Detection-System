FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build
COPY common-lib ./common-lib
RUN mvn -B -f common-lib/pom.xml install -DskipTests
COPY anomaly-detection/pom.xml ./anomaly-detection/pom.xml
RUN mvn -B -f anomaly-detection/pom.xml dependency:go-offline
COPY anomaly-detection/src ./anomaly-detection/src
RUN mvn -B -f anomaly-detection/pom.xml package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /build/anomaly-detection/target/anomaly-detection-2.0.0.jar /app/anomaly-detection.jar
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/anomaly-detection.jar"]
