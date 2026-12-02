FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

# Imagen glibc (no alpine): la compresión snappy del productor (guía 3.3.2) usa una
# librería nativa de snappy-java que no trae binarios para musl.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --uid 1001 app
COPY --from=build /workspace/target/ms-pedidos360-kafka-0.0.1-SNAPSHOT.jar app.jar
USER app
EXPOSE 8888
ENTRYPOINT ["java", "-jar", "app.jar"]
