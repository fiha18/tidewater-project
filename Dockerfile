ARG MAVEN_IMAGE=maven:3.9.9-eclipse-temurin-21
ARG JAVA_IMAGE=eclipse-temurin:21.0.6_7-jre
FROM ${MAVEN_IMAGE} AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -DskipTests dependency:go-offline
COPY src src
RUN mvn -B -DskipTests -Dproject.build.outputTimestamp=2026-12-28T00:00:00Z package

FROM ${JAVA_IMAGE}
RUN useradd --system --create-home --uid 10001 tidewater
RUN apt-get update \
    && apt-get install --no-install-recommends -y curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
USER tidewater
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --retries=6 CMD curl --fail --silent http://127.0.0.1:${PORT:-8080}/actuator/health/readiness | grep -q 'UP' || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
