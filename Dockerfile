FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -DskipTests dependency:go-offline
COPY src src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home --uid 10001 tidewater
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
USER tidewater
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
