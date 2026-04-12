FROM maven:3.9.9-eclipse-temurin-23 AS build

WORKDIR /build

COPY pom.xml ./pom.xml
COPY rewriter/pom.xml ./rewriter/pom.xml
COPY rewriter/src ./rewriter/src

RUN mvn -f rewriter/pom.xml -DskipTests package

FROM eclipse-temurin:23-jre
WORKDIR /app
COPY --from=build /build/rewriter/target/*.jar app.jar

EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]