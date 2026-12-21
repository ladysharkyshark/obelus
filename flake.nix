{
  description = "Obelus, an Android music player: development shell";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = { nixpkgs, rust-overlay, ... }:
    let
      system = "x86_64-linux";

      pkgs = import nixpkgs {
        inherit system;
        overlays = [ rust-overlay.overlays.default ];
        config = {
          # Using this flake accepts Google's Android SDK license:
          # https://developer.android.com/studio/terms
          android_sdk.accept_license = true;
          # Everything unfree in the shell, by name. Anything else is refused.
          allowUnfreePredicate = pkg: builtins.elem (nixpkgs.lib.getName pkg) [
            "claude-code"
            # The SDK parts, each with the archive it is unpacked from.
            "android-sdk-build-tools" "build-tools"
            "android-sdk-cmdline-tools" "cmdline-tools"
            "android-sdk-ndk" "ndk"
            "android-sdk-platform-tools" "platform-tools"
            "android-sdk-platforms" "platforms"
            "android-sdk-tools" "tools"
          ];
        };
      };

      # Keep compileSdk, buildToolsVersion and ndkVersion in Gradle equal to these.
      platform = "37.2";
      buildTools = "37.0.0";
      ndk = "30.0.16248370";

      android = pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ platform ];
        buildToolsVersions = [ buildTools ];
        includeNDK = true;
        ndkVersions = [ ndk ];
        includeCmake = false;
        includeEmulator = false;
      };

      sdk = "${android.androidsdk}/libexec/android-sdk";

      rust = pkgs.rust-bin.stable.latest.default.override {
        extensions = [ "rust-src" "rust-analyzer" ];
        targets = [ "aarch64-linux-android" ];
      };

      jdk = pkgs.jdk21;
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = [
          pkgs.claude-code
          rust
          pkgs.cargo-ndk
          pkgs.cmake # Builds libopus.
          android.androidsdk
          jdk
          pkgs.gradle_9
          pkgs.kotlin-language-server
        ];

        ANDROID_HOME = sdk;
        ANDROID_NDK_ROOT = "${sdk}/ndk/${ndk}";
        JAVA_HOME = jdk.home;
        # The aapt2 that Gradle downloads does not run under Nix, so use the SDK's.
        GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildTools}/aapt2";
      };
    };
}
