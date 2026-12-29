#!/bin/sh
if command -v gradle >/dev/null 2>&1; then
    exec gradle "$@"
fi
echo "Gradle 8.8 tidak ditemukan. Silakan buka proyek ini di Android Studio." >&2
exit 1
