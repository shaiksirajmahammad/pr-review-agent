# ---- Build stage: Maven + JDK, builds the jar ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

# Download dependencies first (cached until pom.xml changes)
COPY pom.xml .


COPY src/ src/
RUN mvn -q -B -DskipTests package && cp target/*.jar app.jar

# ---- Run stage: only the JRE and the jar ----
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 app && mkdir -p /app/data && chown app /app/data
USER app
VOLUME /app/data
COPY --from=build /app/app.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]