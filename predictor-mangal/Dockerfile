FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build
COPY common-lib ./common-lib
RUN mvn -B -f common-lib/pom.xml install -DskipTests
COPY predictor-mangal/pom.xml ./predictor-mangal/pom.xml
RUN mvn -B -f predictor-mangal/pom.xml dependency:go-offline
COPY predictor-mangal/src ./predictor-mangal/src
RUN mvn -B -f predictor-mangal/pom.xml package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /build/predictor-mangal/target/predictor-mangal-2.0.0.jar /app/predictor-mangal.jar
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/predictor-mangal.jar"]
