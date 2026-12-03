#!/bin/sh
# shot.sh <name> <Activity> [extras] [keys] [wait]
cd $D && timeout 900 mvn -q -B test -Dtest=Shots#home -Dshots.dir=$D/shots -Dshot="$1" -Dact="$2" -Dextras="$3" -Dkeys="$4" -Dwait="${5:-12000}" -Dh="${H:-1080}" $X 2>&1 | grep -E "SHOT|Tests run:|Exception|Caused|at com.yosemite" | head -12
