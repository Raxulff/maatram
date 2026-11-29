#!/bin/sh
# Render gives the database as host/port/name parts; Spring needs a JDBC URL.
if [ -z "$DB_URL" ] && [ -n "$DB_HOST" ]; then
  export DB_URL="jdbc:postgresql://${DB_HOST}:${DB_PORT:-5432}/${DB_NAME}"
fi
exec java $JAVA_OPTS -jar /app/app.jar
