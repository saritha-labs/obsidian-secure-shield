# Build stage
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /src
COPY . .
RUN ./gradlew --no-daemon bootJar

# Runtime stage: non-root user, no build tools, read-only friendly
FROM eclipse-temurin:21-jre-jammy
RUN groupadd --system shield && useradd --system --gid shield --home /app shield
WORKDIR /app
COPY --from=build /src/build/libs/*.jar app.jar
USER shield
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
