FROM eclipse-temurin:24-jdk-noble AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src/ src/
# the tests run in CI
RUN ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:24-jre-noble
RUN useradd --system --create-home terminology
USER terminology
WORKDIR /home/terminology
COPY --from=build /src/target/fhir-terminology-service-0.1.0.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
