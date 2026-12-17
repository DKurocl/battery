# Battery dependencies

Library: com.google.mlkit:genai-prompt:1.0.0 | The owner requested Gemini Nano. This public Android API uses the device model through AICore. No platform API in the pinned SDK provides the same access.

Only an explicit summary request initializes ML Kit. Remove the SDK startup provider, transport scheduler components and network permissions from the merged app. Android may provision the model separately after confirmation. No model weights ship inside the app.

The standalone APK uses compressed DEX to reduce transfer size. ART can require extra work and space at install time. Native libraries remain uncompressed and 16 KB aligned. The APK budget measures the download, not installed footprint or startup performance.
