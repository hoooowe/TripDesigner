FROM node:20-alpine AS frontend-build
WORKDIR /workspace
COPY frontend/package.json frontend/package-lock.json ./frontend/
RUN --mount=type=cache,target=/root/.npm npm --prefix frontend ci
COPY frontend ./frontend
RUN npm --prefix frontend run build

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY . .
COPY --from=frontend-build /workspace/services/trip-core-service/src/main/resources/static ./services/trip-core-service/src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -ntp -pl services/trip-core-service -am clean package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/services/trip-core-service/target/trip-core-service-0.2.0-SNAPSHOT-exec.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java","-jar","/app/app.jar"]
ENV SPRING_PROFILES_ACTIVE=prod,cloud
