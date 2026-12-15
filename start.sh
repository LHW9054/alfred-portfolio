#!/bin/zsh
# 빌드 후 백그라운드 실행 (터미널을 닫아도 계속 동작). 로그: logs/out.log
cd "$(dirname "$0")"
[ -f alfred.pid ] && kill -0 $(cat alfred.pid) 2>/dev/null && { echo "이미 실행 중 (pid $(cat alfred.pid))"; exit 0; }
./mvnw -q -DskipTests package || exit 1
mkdir -p logs
nohup java -jar target/alfred-0.0.1-SNAPSHOT.jar > logs/out.log 2>&1 &
echo $! > alfred.pid
# 충전 중일 때는 맥이 잠들지 않게 (서버가 켜져 있는 동안만. 배터리일 때는 평소처럼 잠듦)
caffeinate -s -w $! >/dev/null 2>&1 &
echo "Alfred 시작 (pid $!) → http://localhost:8100  /  폰(같은 와이파이): http://$(scutil --get LocalHostName | tr A-Z a-z).local:8100"
