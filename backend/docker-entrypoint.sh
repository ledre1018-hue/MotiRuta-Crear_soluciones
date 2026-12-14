#!/bin/sh
# Render entrega DATABASE_URL=postgresql://usuario:clave@host/base?sslmode=require.
# La app usa DB_URL en formato JDBC (jdbc:postgresql://host/base) y las
# credenciales llegan aparte por DB_USER/DB_PASSWORD, así que solo se
# reescribe el esquema y se descarta usuario/clave y la query de este URL.
if [ -n "$DATABASE_URL" ] && [ -z "$DB_URL" ]; then
  resto=${DATABASE_URL#*://}
  hostdb=${resto#*@}
  hostdb=${hostdb%%\?*}
  export DB_URL="jdbc:postgresql://${hostdb}"
fi
exec java -jar /app/app.jar "$@"
