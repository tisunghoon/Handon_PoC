FROM gradle:8.14.3-jdk21 AS builder
WORKDIR /src
COPY server/ .
RUN gradle bootJar --no-daemon
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=builder /src/build/libs/handon.jar app.jar
ENTRYPOINT ["java","-jar","app.jar"]
