#!/usr/bin/env bash
# Drives Figma desktop's own copy and paste, so designs move between files with
# every layer, instance and style intact. Hyprland + XWayland only: keys go
# through hyprctl, and the one click that gives a tab's canvas focus goes
# through /dev/uinput (the user needs rw on it), because hyprctl mouse events
# never reach Figma.
#
#   figma-clipboard.sh tab   "<file title>"   bring that file's tab to the front
#   figma-clipboard.sh click                  click the middle of the canvas
#   figma-clipboard.sh key   c|v              send Ctrl+C or Ctrl+V to Figma
#
# The click lands wherever the canvas is, so before each click move the
# viewport (through the bridge) to empty canvas: a click on a node selects it,
# and a click on empty canvas clears the selection. See SKILL.md, "Moving
# between files", for the order of steps.
set -euo pipefail

sig() {
  local d
  for d in /run/user/"$(id -u)"/hypr/*/; do
    if HYPRLAND_INSTANCE_SIGNATURE=$(basename "$d") hyprctl version -j >/dev/null 2>&1; then
      basename "$d"
      return
    fi
  done
  echo "no running Hyprland instance" >&2
  exit 1
}
export HYPRLAND_INSTANCE_SIGNATURE=${HYPRLAND_INSTANCE_SIGNATURE_OVERRIDE:-$(sig)}

window() { hyprctl clients -j | jq -r '.[] | select(.class=="figma-desktop") | .address' | head -1; }
title() { hyprctl clients -j | jq -r --arg w "$1" '.[] | select(.address==$w) | .title'; }
shortcut() { hyprctl dispatch "hl.dsp.send_shortcut({ mods = \"$2\", key = \"$3\", window = \"address:$1\" })" >/dev/null; }

W=$(window)
[ -n "$W" ] || { echo "Figma desktop isn't running" >&2; exit 1; }

case "${1:-}" in
  tab)
    want=${2:?file title}
    for _ in $(seq 1 15); do
      case "$(title "$W")" in "$want - Figma") exit 0 ;; esac
      shortcut "$W" CTRL Tab
      sleep 1.2
    done
    echo "no Figma tab titled '$want'" >&2
    exit 1
    ;;
  click)
    read -r x y w h < <(hyprctl clients -j | jq -r --arg w "$W" '.[] | select(.address==$w) | "\(.at[0]) \(.at[1]) \(.size[0]) \(.size[1])"')
    # The canvas sits between the layers panel (~300px) and the design panel (~240px).
    cx=$((x + 300 + (w - 540) / 2)) cy=$((y + h / 2))
    before=$(hyprctl cursorpos) focused=$(hyprctl activewindow -j | jq -r '.address // empty')
    hyprctl dispatch "hl.dsp.cursor.move({ x = $cx, y = $cy })" >/dev/null
    python3 - <<'PY'
import fcntl, os, struct, time
UI_SET_EVBIT, UI_SET_KEYBIT, UI_SET_RELBIT = 0x40045564, 0x40045565, 0x40045566
UI_DEV_CREATE, UI_DEV_DESTROY = 0x5501, 0x5502
EV_SYN, EV_KEY, EV_REL, BTN_LEFT = 0, 1, 2, 0x110
fd = os.open("/dev/uinput", os.O_WRONLY | os.O_NONBLOCK)
fcntl.ioctl(fd, UI_SET_EVBIT, EV_KEY); fcntl.ioctl(fd, UI_SET_KEYBIT, BTN_LEFT)
fcntl.ioctl(fd, UI_SET_EVBIT, EV_REL); fcntl.ioctl(fd, UI_SET_RELBIT, 0); fcntl.ioctl(fd, UI_SET_RELBIT, 1)
os.write(fd, struct.pack("80sHHHHi", b"figma-clipboard", 3, 1, 1, 1, 0) + bytes(4 * 64 * 4))
fcntl.ioctl(fd, UI_DEV_CREATE)
time.sleep(0.6)  # let the compositor pick up the new device
ev = lambda t, c, v: os.write(fd, struct.pack("llHHi", 0, 0, t, c, v))
ev(EV_KEY, BTN_LEFT, 1); ev(EV_SYN, 0, 0); time.sleep(0.05)
ev(EV_KEY, BTN_LEFT, 0); ev(EV_SYN, 0, 0); time.sleep(0.2)
fcntl.ioctl(fd, UI_DEV_DESTROY); os.close(fd)
PY
    hyprctl dispatch "hl.dsp.cursor.move({ x = ${before%,*}, y = ${before#*, } })" >/dev/null
    [ -n "$focused" ] && [ "$focused" != "$W" ] && hyprctl dispatch "hl.dsp.focus({ window = \"address:$focused\" })" >/dev/null
    exit 0
    ;;
  key)
    case "${2:-}" in c | v) shortcut "$W" CTRL "$2" ;; *) echo "key takes c or v" >&2; exit 1 ;; esac
    sleep 1.5
    ;;
  *)
    sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'
    exit 1
    ;;
esac
