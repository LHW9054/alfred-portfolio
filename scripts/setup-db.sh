#!/bin/zsh
# Alfred DB 설치: 새 맥(또는 DB 를 처음부터)에서 한 번 실행
#   ./scripts/setup-db.sh                         → MySQL 확인 · 설정 파일 만들기 · alfred_db 와 표 만들기
#   ./scripts/setup-db.sh --restore 백업.sql       → 위 + 백업 파일(월말 백업 .sql)로 데이터 되살리기
#
# 하는 일
#  1. MySQL 이 깔려 있는지, 켜져 있는지 확인 (없으면 설치 방법을 알려 주고 멈춤)
#  2. src/main/resources/application-local.properties 가 없으면 예시 파일에서 만듦
#  3. Alfred 전용 DB 계정(alfred, alfred_db 만 읽고 쓰기)이 없으면 MySQL root 비밀번호를 한 번 물어 만들고,
#     그 계정과 무작위 비밀번호를 설정 파일에 넣음 (root 비밀번호는 어디에도 저장하지 않음)
#     alfred_db (utf8mb4) 를 만들고 schema.sql 로 표를 모두 만듦 (이미 있으면 그대로 둠 — 지우지 않음)
#  4. --restore 를 주면 그 .sql 을 alfred_db 에 넣음 (같은 표는 백업 내용으로 바뀜, 먼저 물어봄)
# 서버(./start.sh)를 켜면 같은 schema.sql 과 SchemaUpgrade 로 빠진 표·칸을 또 맞추므로, 이 스크립트 없이도 동작은 함.
set -e
cd "$(dirname "$0")/.."

PROPS=src/main/resources/application-local.properties
MYSQL=$(command -v mysql || echo /opt/homebrew/bin/mysql)

echo "① MySQL 확인"
if [[ ! -x "$MYSQL" ]]; then
  echo "❌ MySQL 이 없어요. 터미널에서:  brew install mysql && brew services start mysql"
  exit 1
fi
if ! "$MYSQL" --version >/dev/null 2>&1; then echo "❌ mysql 을 실행할 수 없어요"; exit 1; fi

echo "② 설정 파일"
if [[ ! -f $PROPS ]]; then
  cp src/main/resources/application-local.properties.example $PROPS
  chmod 600 $PROPS
  echo "   $PROPS 를 만들었어요 (메일 보내기는 ./scripts/set-mail-password.sh)"
else
  echo "   이미 있어요: $PROPS"
fi
grep -q '^spring.datasource.username=' $PROPS || echo 'spring.datasource.username=' >> $PROPS
USER_NAME=${DB_USERNAME:-$(grep '^spring.datasource.username=' $PROPS | head -1 | cut -d= -f2-)}
export MYSQL_PWD=$(grep '^spring.datasource.password=' $PROPS | head -1 | cut -d= -f2-)
m() { "$MYSQL" -u"${USER_NAME:-root}" --default-character-set=utf8mb4 "$@"; }

echo "③ Alfred 전용 계정 · alfred_db"
if [[ "$USER_NAME" != alfred ]] || ! m alfred_db -e "SELECT 1" >/dev/null 2>&1; then
  printf "   MySQL root 비밀번호 (화면에 안 보여요, 저장하지 않아요): "
  read -rs rootpw; echo
  pw="Af$(openssl rand -hex 14)_Q9"   # MySQL 비밀번호 규칙(대·소문자·숫자·특수문자)에 맞는 무작위 값
  MYSQL_PWD="$rootpw" "$MYSQL" -uroot -e "CREATE DATABASE IF NOT EXISTS alfred_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
    CREATE USER IF NOT EXISTS 'alfred'@'localhost' IDENTIFIED BY '$pw'; ALTER USER 'alfred'@'localhost' IDENTIFIED BY '$pw';
    GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES, LOCK TABLES, SHOW VIEW, TRIGGER, CREATE VIEW ON alfred_db.* TO 'alfred'@'localhost';" \
    || { echo "❌ MySQL 에 접속할 수 없어요. 켜져 있는지(brew services start mysql)와 root 비밀번호를 확인해 주세요"; exit 1; }
  unset rootpw
  # 이 맥의 설정 파일에만 저장 (저장소에는 안 올라감 — .gitignore)
  /usr/bin/sed -i '' -e "s|^spring.datasource.username=.*|spring.datasource.username=alfred|" -e "s|^spring.datasource.password=.*|spring.datasource.password=$pw|" $PROPS
  USER_NAME=alfred; export MYSQL_PWD="$pw"; unset pw
  echo "   전용 계정 alfred 를 만들었어요 (alfred_db 만 읽고 쓸 수 있음)"
fi
m alfred_db -e "SELECT 1" >/dev/null || { echo "❌ alfred_db 에 접속할 수 없어요"; exit 1; }

echo "④ 표 만들기"
m alfred_db < src/main/resources/schema.sql
echo "   표 $(m -N alfred_db -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='alfred_db'")개"

if [[ "$1" == "--restore" ]]; then
  FILE="$2"
  [[ -f "$FILE" ]] || { echo "❌ 백업 파일이 없어요: $FILE"; exit 1; }
  printf "⑤ '%s' 로 alfred_db 를 되살릴까요? 같은 표는 백업 내용으로 바뀌어요 (y/N): " "$(basename "$FILE")"
  read -r ok
  if [[ "$ok" == "y" || "$ok" == "Y" ]]; then
    m alfred_db < "$FILE"
    echo "   되살렸어요"
  else
    echo "   건너뜀"
  fi
fi

echo "✅ 끝. 서버 켜기: ./start.sh  ·  DB 상태 기록: ./scripts/db-status.sh"
