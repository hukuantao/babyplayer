#!/usr/bin/env bash
# 打包 Windows 电脑版：
#   1. Gradle 构建 fat jar（含 Kotlin 运行时和 JavaFX）
#   2. jlink 生成精简 Java 运行时，与 jar、启动脚本一起放进免安装目录
#   3. 有 WiX 时再用 jpackage 生成 .exe 安装包（输出到 dist/jpackage）
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-D:/AICoding/.android-dev/jdk17}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-D:/AICoding/.android-dev/gradle-home}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--Duser.home=D:/AICoding/.android-dev/home -Djava.io.tmpdir=D:/AICoding/.android-dev/tmp}"
export TMP="${TMP:-D:/AICoding/.android-dev/tmp}"
export TEMP="$TMP"

GRADLE="${GRADLE:-D:/AICoding/.android-dev/gradle-8.9/bin/gradle.bat}"
JPACKAGE="$JAVA_HOME/bin/jpackage"
JLINK="$JAVA_HOME/bin/jlink"

"$GRADLE" --no-daemon -p desktop fatJar || exit 1

DIST="desktop/build/dist"
PORTABLE="$DIST/BabyPlayer Desktop"
rm -rf "$DIST"
mkdir -p "$PORTABLE/app"

cp desktop/build/fat/BabyPlayer.jar "$PORTABLE/app/BabyPlayer.jar"

"$JLINK" \
  --add-modules java.base,java.desktop,java.logging,java.prefs,java.xml,java.datatransfer,jdk.unsupported \
  --strip-debug --no-header-files --no-man-pages --compress=2 \
  --output "$PORTABLE/runtime" || exit 1

cat > "$PORTABLE/BabyPlayer.bat" <<'EOF'
@echo off
setlocal
set "DIR=%~dp0"
start "" "%DIR%runtime\bin\javaw.exe" -Dfile.encoding=UTF-8 -jar "%DIR%app\BabyPlayer.jar" %*
EOF

cat > "$PORTABLE/BabyPlayer.vbs" <<'EOF'
Set shell = CreateObject("WScript.Shell")
dir = Left(WScript.ScriptFullName, InStrRev(WScript.ScriptFullName, "\"))
args = ""
For Each a In WScript.Arguments
  args = args & " """ & a & """"
Next
shell.Run """" & dir & "runtime\bin\javaw.exe"" -Dfile.encoding=UTF-8 -jar """ & dir & "app\BabyPlayer.jar""" & args, 0, False
EOF

echo "免安装版输出：$PORTABLE（双击 BabyPlayer.vbs 或 BabyPlayer.bat 启动）"

# 有 WiX 时再打一个 .exe 安装包
mkdir -p "$DIST/jpackage"
if "$JPACKAGE" \
    --type exe \
    --name "BabyPlayer Desktop" \
    --input desktop/build/fat \
    --main-jar BabyPlayer.jar \
    --main-class com.babyplayer.desktop.MainKt \
    --java-options "-Dfile.encoding=UTF-8" \
    --win-shortcut \
    --win-menu \
    --win-dir-chooser \
    --dest "$DIST/jpackage" >/dev/null 2>&1; then
  echo "安装包输出：$DIST/jpackage/*.exe"
else
  echo "未检测到 WiX Toolset 或无法写入目标目录，跳过 .exe 安装包；可直接使用免安装版目录。"
  rm -rf "$DIST/jpackage"
fi
