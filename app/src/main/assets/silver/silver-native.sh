#!/system/bin/sh
exec 2>/dev/null
set -eu
pkg="$1"
dir="$2"
file=$dir/Config/UserDeviceProfiles.ini
pidof "$pkg" >/dev/null && exit 3
[ -d "$dir/Saved" ] || exit 4
size=$(wm size | sed -n 's/.*: *\([0-9][0-9]*x[0-9][0-9]*\)[[:space:]]*$/\1/p' | tail -n 1)
x=${size%x*}
y=${size#*x}
[ "$x" -gt 0 ] && [ "$y" -gt 0 ] || exit 2
[ "$x" -ge "$y" ] || x=$y
[ ! -L "$dir/Config" ] && [ ! -L "$file" ] || exit 5
mkdir -p "$dir/Config"
profile() {
    for p in Android Android_Low Android_Mid Android_High; do
        printf '[%s DeviceProfile]\nCVars=r.Mobile.DesiredResX=%s\n' "$p" "$1"
    done
}
if [ -e "$file" ]; then
    [ -f "$file" ] || exit 5
    old=$(sed -n '2s/^CVars=r\.Mobile\.DesiredResX=\([0-9][0-9]*\)$/\1/p' "$file")
    [ -n "$old" ] && profile "$old" | cmp - "$file" >/dev/null || exit 5
fi
tmp=$(mktemp "$dir/Config/.silver.XXXXXX")
trap 'rm -f "$tmp"' EXIT
profile "$x" >"$tmp"
chmod 660 "$tmp"
if [ "$(id -u)" = 0 ]; then
    owner=$(stat -c '%u:%g' "$dir/Saved")
    chown "$owner" "$tmp"
    if [ "$(stat -c %u "$dir/Config")" = 0 ]; then
        chown "$owner" "$dir/Config"
    fi
fi
profile "$x" | cmp - "$tmp" >/dev/null
mv -f "$tmp" "$file"
profile "$x" | cmp - "$file" >/dev/null
printf '修改成功\n'
