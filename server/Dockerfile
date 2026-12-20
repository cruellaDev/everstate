FROM eclipse-temurin:21-jdk@sha256:c861c938f5ca89b5f2c22ac53d1dc270a1b029bace4fbccb6aa7966d569656d0 AS build
WORKDIR /app
COPY . .
# Build context "legal" is the repository root: the JAR embeds these files and the build reads VERSION.
COPY --from=legal LICENSE NOTICE THIRD-PARTY-NOTICES VERSION /
RUN ./gradlew --no-daemon bootJar
FROM eclipse-temurin:21-jre@sha256:6685f53f44eb3e4878625c6995e05384066e9d400df2eb18fcc7888740492ec7
WORKDIR /app
COPY --from=build /app/build/libs/*.jar /app/server.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/server.jar"]
