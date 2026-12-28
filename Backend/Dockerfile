# Stage 1: Build with Maven & Eclipse Temurin Java 25
FROM maven:3.9.15-eclipse-temurin-25 AS build
WORKDIR /workspace
COPY Backend/pom.xml Backend/pom.xml
COPY Backend/src Backend/src
COPY Frontend Frontend
WORKDIR /workspace/Backend
RUN mkdir -p /root/.m2 && printf '<settings><mirrors><mirror><id>google-maven-central</id><name>GCS Maven Central mirror</name><url>https://maven-central.storage-download.googleapis.com/maven2/</url><mirrorOf>central</mirrorOf></mirror></mirrors></settings>' > /root/.m2/settings.xml
RUN mvn -B package -DskipTests

# Stage 2: Minimal Java 25 runtime with non-root user
FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S scopewing && adduser -S scopewing -G scopewing
COPY --from=build /workspace/Backend/target/*.jar /app/scopewing.jar
USER scopewing

ENV SERVER_PORT=8080
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/api/health || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/scopewing.jar"]
