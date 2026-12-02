# Fuente: `source scripts/env.sh` — toolchain local de NCI Dock (sin instalaciones globales).
export JAVA_HOME="$(ls -d "$HOME"/Library/Java/NCIDockToolchain/jdk-17*/Contents/Home 2>/dev/null | head -1)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export DEVELOPER_DIR="/Applications/Xcode.app/Contents/Developer"
