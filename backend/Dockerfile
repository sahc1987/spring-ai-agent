# Build with the Maven wrapper, run on a JRE only. Tests need Docker, so they run outside the image (./mvnw verify).
FROM eclipse-temurin:25.0.5.1_2-jdk AS build
WORKDIR /src
# mvnw downloads the .tar.gz instead of the .zip when unzip is missing, and the pinned checksum is the .zip's
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
COPY . .
RUN sh mvnw -q -B -DskipTests package

FROM eclipse-temurin:25.0.5.1_2-jre
WORKDIR /app
COPY --from=build /src/target/agent-*.jar app.jar
USER 65534
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "app.jar"]
