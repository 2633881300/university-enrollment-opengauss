FROM eclipse-temurin:21-jre
WORKDIR /srv
COPY classes/ ./classes/
COPY lib/opengauss-jdbc-6.0.2.jar ./lib/opengauss-jdbc-6.0.2.jar
COPY schema.sql ./
COPY assets/ ./assets/
USER 10001:10001
EXPOSE 8080
CMD ["java", "-cp", "classes:lib/*", "CourseWeb"]
