FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY . .
RUN chmod +x gradlew \
 && ok=0 \
 && for attempt in 1 2 3; do \
      if ./gradlew bootJar --no-daemon -x test; then ok=1; break; fi; \
      echo "Gradle attempt ${attempt} failed, retrying..."; \
      sleep 15; \
    done \
 && test "$ok" = 1 \
 && mkdir -p /out \
 && find build/libs -name '*.jar' ! -name '*-plain.jar' -exec cp {} /out/app.jar \;

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /out/app.jar /app/app.jar
EXPOSE 6070
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
