# Builds and runs the whole game: server and browser client. Needs only Docker.
#   docker build -t game-night .
#   docker run --rm -p 8080:8080 game-night
# Then open http://localhost:8080

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY engine/pom.xml engine/
COPY engine/src/main engine/src/main
# The engine's build packs the client into the jar.
COPY client client
# The cache keeps downloaded libraries, so only the first build is slow. Tests run outside Docker.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -f engine/pom.xml package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/engine/target/multiplayer-engine-*.jar app.jar
USER nobody
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
