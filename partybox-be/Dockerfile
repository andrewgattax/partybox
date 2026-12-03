# syntax=docker/dockerfile:1
# Immagine del backend partybox-be.
#   docker build -t partybox-be .        (oppure: docker compose build backend)
# I test non girano nella build: richiedono MySQL e Mosquitto (./mvnw test fuori da Docker).

# ---- Build ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src

# Prima solo wrapper e pom: le dipendenze restano in cache finché il pom non cambia
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q dependency:go-offline

COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -DskipTests package \
 && cp target/partybox-be-*.jar /app.jar

# ---- Runtime ----
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system app && useradd --system --gid app --no-create-home app
COPY --from=build --chown=app:app /app.jar /app/app.jar
USER app

# Nel container: profilo "docker" (niente log DEBUG del profilo dev), host dei servizi da env
ENV SPRING_PROFILES_ACTIVE=docker \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
