FROM maven:3.9.9-eclipse-temurin-23 AS build

WORKDIR /build

COPY pom.xml ./pom.xml
COPY connector/pom.xml ./connector/pom.xml
COPY connector/src ./connector/src

RUN mvn -f connector/pom.xml -DskipTests package

FROM eclipse-temurin:23-jre
WORKDIR /app
COPY --from=build /build/connector/target/*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]