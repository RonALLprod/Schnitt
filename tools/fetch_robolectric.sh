#!/bin/sh
# Puts Robolectric's Android jar in the local Maven repository, so the tests never stall downloading it.
set -u
v=14-robolectric-10818077-i7
a=org/robolectric/android-all-instrumented/$v
# Java reads the home from the password database, not from $HOME (they differ in CI containers).
home=$(getent passwd "$(id -u)" 2>/dev/null | cut -d: -f6)
dir="${home:-$HOME}/.m2/repository/$a"
mkdir -p "$dir"
for e in jar pom; do
    name="android-all-instrumented-$v.$e"
    [ -s "$dir/$name" ] && continue
    # Each attempt ends after 15 minutes, or after 60 s below 10 KB/s. Three attempts in all.
    if ! curl -fsSL --connect-timeout 30 --max-time 900 --speed-limit 10000 --speed-time 60 \
            --retry 2 --retry-delay 10 --retry-all-errors -o "$dir/$name.part" "https://repo1.maven.org/maven2/$a/$name"; then
        rm -f "$dir/$name.part"
        echo "::error::No se pudo descargar $name de Maven Central tras 3 intentos"
        exit 1
    fi
    mv "$dir/$name.part" "$dir/$name"
done
python3 -c "import sys,zipfile; sys.exit(zipfile.ZipFile(sys.argv[1]).testzip() is not None)" "$dir/android-all-instrumented-$v.jar" \
    || { rm -f "$dir/android-all-instrumented-$v.jar"; echo "::error::El jar de Robolectric llegó dañado"; exit 1; }
