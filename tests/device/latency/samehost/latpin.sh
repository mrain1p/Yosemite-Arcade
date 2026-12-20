#!/bin/sh
# Same-host test, inside the test container: enter a Moonlight pairing PIN into the test Sunshine. $1 = PIN.
A="lattest:$(cat /root/.config/sunshine/webpass)"; U=https://localhost:47990
TOK=$(curl -s -k -u "$A" $U/api/csrf-token | sed -E 's/.*"csrf_token":"([^"]+)".*/\1/')
PEND=$(curl -s -k -u "$A" -H "X-CSRF-Token: $TOK" $U/api/pin)
echo "pending: $(echo "$PEND" | head -c 160)"
ID=$(echo "$PEND" | grep -o -E '[0-9a-f]{32}' | head -1)
curl -s -k -u "$A" -H "X-CSRF-Token: $TOK" -H "Content-Type: application/json" -X POST $U/api/pin \
  -d "{\"pairing_id\":\"$ID\",\"pin\":\"$1\",\"name\":\"streamer\"}"; echo
