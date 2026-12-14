#!/usr/bin/env bash
# A narrow door to a phone: the only adb commands the automated smoke test may run.
# Everything is limited to the debug build's own package, so no other app, no system setting
# and none of the phone's files are touched. Anything not listed here is refused.
set -euo pipefail
PKG="com.xnotes.debug"
ADB="${ADB:-adb}"
cmd="${1:-}"; shift || true
case "$cmd" in
  devices)    "$ADB" devices ;;
  install)    # only an APK whose name says debug, and never with -d (downgrade) or -g (grant all)
              [[ "${1:-}" == *Debug*.apk || "${1:-}" == *debug*.apk ]] || { echo "refused: not a debug APK" >&2; exit 2; }
              "$ADB" install -r "$1" ;;
  launch)     "$ADB" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 ;;
  stop)       "$ADB" shell am force-stop "$PKG" ;;
  tap)        "$ADB" shell input tap "$1" "$2" ;;
  swipe)      "$ADB" shell input swipe "$1" "$2" "$3" "$4" "${5:-300}" ;;
  text)       "$ADB" shell input text "${1// /%s}" ;;
  back)       "$ADB" shell input keyevent KEYCODE_BACK ;;
  share-text) # what "Share to xnotes" from another app sends: plain text (letters, digits and . , : / _ - only)
              [[ "${1:-}" =~ ^[A-Za-z0-9\ .,:/_-]+$ ]] || { echo "refused: unsupported characters" >&2; exit 2; }
              "$ADB" shell "am start -n $PKG/com.xnotes.ShareReceiverActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '$1'" ;;
  screenshot) "$ADB" exec-out screencap -p > "$1" ;;
  logcat)     "$ADB" logcat -d -t 500 --pid="$("$ADB" shell pidof "$PKG" | tr -d '\r')" ;;
  crashes)    "$ADB" logcat -d -b crash ;;
  uninstall-debug) "$ADB" uninstall "$PKG" ;;
  *) echo "refused: '$cmd' is not an allowed command" >&2; exit 2 ;;
esac
