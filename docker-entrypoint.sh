#!/bin/sh
# DATABASE_URL (as Neon gives it: postgresql://user:password@host/db?sslmode=require) wins over everything else.
if [ -n "$DATABASE_URL" ]; then
  rest="${DATABASE_URL#*://}"
  creds="${rest%%@*}"
  export DB_USERNAME="${creds%%:*}"
  export DB_PASSWORD="${creds#*:}"
  # the direct address, not Neon's pooler (the pooler can trip over the server's prepared statements)
  export DB_URL="jdbc:postgresql://$(echo "${rest#*@}" | sed 's/-pooler\././')"
  echo "Database: ${rest#*@}" | sed 's/?.*//'
# Render gives its own database as host/port/name parts; Spring needs a JDBC URL.
elif [ -z "$DB_URL" ] && [ -n "$DB_HOST" ]; then
  export DB_URL="jdbc:postgresql://${DB_HOST}:${DB_PORT:-5432}/${DB_NAME}"
fi
exec java $JAVA_OPTS -jar /app/app.jar
