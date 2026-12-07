#!/bin/sh
# Gradle wrapper script
export GRADLE_HOME=/data/user/0/com.androidharness.app/files/linux/opt/gradle
export PATH=$GRADLE_HOME/bin:$PATH
exec gradle "$@"
