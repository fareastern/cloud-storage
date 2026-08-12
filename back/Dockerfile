FROM gradle:8.14-jdk21 AS build
WORKDIR /workspace
COPY . .
RUN gradle --no-daemon clean bootJar

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home cloud
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
RUN mkdir -p /var/lib/cloud-storage && chown -R cloud:cloud /app /var/lib/cloud-storage
USER cloud
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
