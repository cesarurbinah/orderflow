# Etapa 1: compilar. Las pruebas corren en CI (necesitan Docker para Testcontainers).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B dependency:go-offline
COPY src/ src/
RUN ./mvnw -B package -DskipTests
RUN cp target/*.jar app.jar && java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# Etapa 2: solo el JRE y la aplicación, con un usuario sin privilegios.
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --no-create-home orderflow
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER orderflow
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
