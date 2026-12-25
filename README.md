# ClipBack

shadowplay instant replay but for real life audio. your phone keeps the last 20 seconds of sound in memory, you say something like "hey, clip that" and it saves it. that's it

you can set the phrase to whatever you want. longer ones work way better than short ones. works with the screen off too

there's also a voice lock if you don't want your friends setting it off. it's not perfect, don't treat it like actual security

## privacy stuff

- the 20 seconds only sits in RAM and keeps getting overwritten. nothing gets saved unless you say the phrase or hit the button
- the app doesn't have internet permission so it can't upload anything
- clips stay inside the app unless you share them or pick another folder
- backups are turned off so your clips don't end up in the cloud
- the voice lock saves a voiceprint (just numbers, not a recording). it's encrypted and you can delete it whenever
- android shows the green mic dot while it's on
- can't promise zero trace ever stays in RAM or on the storage chip, no app really can

recording people without telling them is illegal in some places so look that up

## how to build it

android 10+, 64 bit arm phone. english only

you need the android sdk (build-tools 37.0.0 and platform 37.0), kotlin 2.4.20, java, and your own signing key

```sh
app/fetch.sh            # downloads the speech models, they're not in the repo
export ANDROID_SDK=/path/to/sdk
export KOTLIN=/path/to/kotlinc
export KEYSTORE=/path/to/your.jks
export KEYPASS=yourpassword
app/build.sh release
```

apk ends up in `app/out/release/ClipBack.apk`, put it on your phone and install it. the gradle files are there for android studio but i haven't tried them

## how to use it

1. open it, hit start, allow the mic
2. change the phrase if you want
3. do the "teach it" thing, it helps a lot
4. say the phrase after something happens
5. clips are in the library tab

if you restart your phone you have to tap the notification to start it again, android won't let it do that by itself

it'll miss you sometimes and probably clip random stuff sometimes. mostly tested on an emulator so far

## stuff it uses

sherpa-onnx, onnx runtime, kroko speech model (banafo), titanet (nvidia). they all have their own licenses
