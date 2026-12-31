# ---- Build stage: compile and package the jar --------------------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app

# Download dependencies first so they are cached until pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
#RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

COPY src/ src/
RUN ./mvnw -q -B -DskipTests package && cp target/*.jar app.jar

# ---- Run stage: only the JRE and the jar ------------------------------------------------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 app && mkdir -p /app/data && chown app /app/data
USER app
# Review history (H2 file). Mount a volume here to keep it, or use PostgreSQL via JDBC_DATABASE_URL.
VOLUME /app/data
COPY --from=build /app/app.jar app.jar

EXPOSE 8080
# Pass GEMINI_API_KEY, GITHUB_TOKEN (or the GitHub App settings), APP_JWT_SECRET etc. with -e or --env-file.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
