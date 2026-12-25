base="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/.tools"
export JAVA_HOME="$base/jdk" ANDROID_HOME="$base/sdk" GRADLE_USER_HOME="$base/cache" ANDROID_USER_HOME="$base/android"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/34.0.0:$base/gradle-8.9/bin:$PATH"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd" PATH="$ANDROID_HOME/emulator:$PATH"
