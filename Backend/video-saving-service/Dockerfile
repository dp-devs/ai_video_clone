FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app

COPY pom.xml .
COPY api-gateway/pom.xml ./api-gateway/
COPY user-service/pom.xml ./user-service/
COPY video-generation-service/pom.xml ./video-generation-service/
COPY video-saving-service/pom.xml ./video-saving-service/

COPY video-saving-service/src ./video-saving-service/src

RUN mvn -pl video-saving-service clean package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=builder /app/video-saving-service/target/*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "app.jar"]