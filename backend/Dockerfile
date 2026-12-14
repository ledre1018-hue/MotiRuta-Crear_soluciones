# Build
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B --no-transfer-progress -DskipTests clean package

# Runtime
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --create-home spring
COPY --from=build /app/target/backend-0.1.0-SNAPSHOT.jar app.jar
COPY docker-entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh && chown -R spring:spring /app
USER spring
EXPOSE 8080
ENTRYPOINT ["/entrypoint.sh"]
