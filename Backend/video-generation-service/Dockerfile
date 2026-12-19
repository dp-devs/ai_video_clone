FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app

COPY pom.xml .
COPY api-gateway/pom.xml ./api-gateway/
COPY user-service/pom.xml ./user-service/
COPY video-generation-service/pom.xml ./video-generation-service/
COPY video-saving-service/pom.xml ./video-saving-service/

COPY video-generation-service/src ./video-generation-service/src

RUN mvn -pl video-generation-service clean package -DskipTests

FROM eclipse-temurin:21-jre-noble
RUN apt-get update --fix-missing && apt-get install -y --no-install-recommends ffmpeg && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=builder /app/video-generation-service/target/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
