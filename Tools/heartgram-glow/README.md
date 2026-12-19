# Optional MediaGlow Rust (debug only)

Use the same checkout/toolchain as for HeartGram's normal debug. The native
kernel is loaded only with the following explicit Gradle property. The ordinary
release and staging variants retain Java. With Rust disabled, or before loaded
/ unavailable at runtime, MediaGlow uses the pixel-identical optimized Java path.

GitHub Actions normally supplies this property for ARM64 debug APKs from
`main`. Other ABIs and release builds are unchanged.

```sh
rustup toolchain install 1.85.1
rustup target add --toolchain 1.85.1 aarch64-linux-android
export RUSTUP_TOOLCHAIN=1.85.1
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
libs="$(mktemp -d)"
bash Tools/heartgram-glow/build-android.sh arm64-v8a "$libs"
NATIVE_TARGET=arm64-v8a ./gradlew :TMessagesProj:assembleDebug "-PheartgramGlowRustDir=$libs"
```

Use the repository's existing ABI selection. For a build that includes more
than one ABI, compile the corresponding library for each in the same directory.
Debug APK application ID, Java package, key selection and minSdk follow the
existing HeartGram build. A local debug key cannot update an installation
signed with the release key. Do not remove the user's installed client to test.

Smoke: enable MediaGlow (photo and dynamic media), open photos and GIFs, swipe
between them, then seek through a video and return to chat. After a successful
background blur the debug log shows `HeartGramGlow: Rust blur completed first
frame`. One message per load. With the property omitted, there is no native
library in the APK and the same visuals use Java. No media or chat data are
logged by the backend check.
