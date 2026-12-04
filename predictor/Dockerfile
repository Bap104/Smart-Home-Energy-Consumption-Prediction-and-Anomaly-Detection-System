FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build
COPY common-lib ./common-lib
RUN mvn -B -f common-lib/pom.xml install -DskipTests
COPY predictor/pom.xml ./predictor/pom.xml
RUN mvn -B -f predictor/pom.xml dependency:go-offline
COPY predictor/src ./predictor/src
RUN mvn -B -f predictor/pom.xml package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /build/predictor/target/predictor-2.0.0.jar /app/predictor.jar
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/predictor.jar"]
