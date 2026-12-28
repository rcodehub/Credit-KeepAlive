#!/bin/sh
# Starts a built image and checks that the web app and the phone server answer, with new and existing data.
# usage: check_image.sh IMAGE NTFY_VERSION
set -eu
image=$1; ntfy=${2#v}
check() {
  docker run -d --name ck -e TRUST_PROXY=1 -e APP_PASSWORD=only-for-this-check -p 8686:8080 -p 2586:2586 -v ck-data:/data "$image" >/dev/null
  for i in $(seq 1 60); do curl -fs http://127.0.0.1:8686/healthz >/dev/null && break; sleep 1; done
  sleep 4
  docker logs ck
  curl -fsS http://127.0.0.1:8686/healthz
  curl -fsS http://127.0.0.1:2586/v1/health
  test "$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8686/api/v1/sync)" = 401
  curl -fsS -o /dev/null http://127.0.0.1:8686/app-icon-180.png
  docker exec ck ntfy --version | grep -F "$ntfy"
  docker exec ck python3 -c "import app; r = app.android_release(); assert r, 'Android app missing'; print('Android app', r['version'])"
  test "$(docker inspect -f '{{.State.Running}}' ck)" = true
  docker rm -f ck >/dev/null
}
check
echo "--- again, with the data from the first start"
check
docker volume rm ck-data >/dev/null
