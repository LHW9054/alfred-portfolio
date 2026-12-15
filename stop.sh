#!/bin/zsh
cd "$(dirname "$0")"
if [ -f alfred.pid ] && kill $(cat alfred.pid) 2>/dev/null; then echo "Alfred 종료"; else echo "실행 중이 아님"; fi
rm -f alfred.pid
