#!/bin/bash
# CanReg5 Headless Linux/Unix Server Launcher
# Runs CanReg5 RMI server (and optionally Derby Network Server) without a GUI.
# Uses 'exec' so systemd signals (SIGTERM) are delivered directly to the JVM.

DIR="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
cd "$DIR"

export PATH="/opt/homebrew/bin:/opt/homebrew/opt/openjdk/bin:/usr/local/bin:/usr/local/opt/openjdk/bin:$PATH"

JAVA_CMD="java"
if [ -x "$DIR/jre/bin/java" ]; then
    JAVA_CMD="$DIR/jre/bin/java"
elif [ -x "$DIR/dist/jre/bin/java" ]; then
    JAVA_CMD="$DIR/dist/jre/bin/java"
fi

# shellcheck disable=SC2086
JAVA_OPTS="${CANREG_JAVA_OPTS:--Xms256m -Xmx1024m}"

if [ -f "dist/CanReg.jar" ]; then
    CP="dist/CanReg.jar:dist/lib/*"
elif [ -f "CanReg.jar" ]; then
    CP="CanReg.jar:lib/*"
else
    echo "Error: CanReg.jar could not be found." >&2
    echo "Please compile with 'ant jar' or ensure CanReg.jar is in the same folder." >&2
    exit 1
fi

exec "$JAVA_CMD" $JAVA_OPTS -Djava.awt.headless=true -cp "$CP" canreg.common.ServerLauncher "$@"
