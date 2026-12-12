#!/usr/bin/env bash
# Проверка списка стратегий на устройстве (отладочная сборка). Пример:
#   tools/probe.sh "-d1|-o1 -r1+s"   [DEVICE]
ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
DEV="${2:-${DZ_DEVICE:-}}"; S=${DEV:+-s $DEV}
"$ADB" $S logcat -c
"$ADB" $S shell "am start-foreground-service -n com.pilotdredd.dreddzapret/.ProbeService --es probe '$1' ${IPS:+--es ips $IPS}" >/dev/null
for i in $(seq 1 200); do
  "$ADB" $S logcat -d -s probe:I | grep -q DONE && break
  "$ADB" $S shell sleep 3
done
"$ADB" $S logcat -d -s probe:I tester:I | grep -E "probe|cluster" | sed 's/^.*probe *: //; s/^.*tester *: //'
