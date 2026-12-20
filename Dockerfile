# ---- Build stage: compile and package the jar --------------------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app

# Download dependencies first so they are cached until pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

COPY src/ src/
RUN ./mvnw -q -B -DskipTests package && cp target/*.jar app.jar

# ---- Run stage: only the JRE and the jar ------------------------------------------------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 app
USER app
COPY --from=build /app/app.jar app.jar

EXPOSE 8080
# Pass GEMINI_API_KEY, GITHUB_TOKEN and (optionally) GITHUB_WEBHOOK_SECRET with -e or --env-file.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
