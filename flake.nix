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
            # Only in the emulator shell.
            "android-sdk-emulator" "emulator"
            "android-sdk-system-image-${emulatorPlatform}-default-x86_64"
            "system-image-${emulatorPlatform}-default-x86_64"
          ];
        };
      };

      # Keep compileSdk, buildToolsVersion and ndkVersion in Gradle equal to these.
      platform = "37.2";
      buildTools = "37.0.0";
      ndk = "30.0.16248370";
      # The Android version in the emulator: the newest one with an image without Google's apps,
      # which is less than half the size of the others.
      emulatorPlatform = "37.0";

      sdkParts = {
        platformVersions = [ platform ];
        buildToolsVersions = [ buildTools ];
        includeNDK = true;
        ndkVersions = [ ndk ];
        includeCmake = false;
        includeEmulator = false;
      };

      jdk = pkgs.jdk21;

      mkDevShell = { sdkParts, rustTargets, env ? { } }:
        let
          android = pkgs.androidenv.composeAndroidPackages sdkParts;
          sdk = "${android.androidsdk}/libexec/android-sdk";
          rust = pkgs.rust-bin.stable.latest.default.override {
            extensions = [ "rust-src" "rust-analyzer" ];
            targets = rustTargets;
          };
        in
        pkgs.mkShell ({
          packages = [
            pkgs.claude-code
            pkgs.codex
            rust
            pkgs.cargo-ndk
            pkgs.cargo-about # For licenses.sh, together with jq.
            pkgs.jq
            pkgs.cmake # Builds libopus.
            android.androidsdk
            jdk
            pkgs.gradle_9
            pkgs.kotlin-language-server
            pkgs.just # Runs the recipes in the justfile.
            pkgs.gh # For issues, pull requests, and the recipe that starts a release.
          ];

          ANDROID_HOME = sdk;
          ANDROID_NDK_ROOT = "${sdk}/ndk/${ndk}";
          # Older names for the same two, which could otherwise point to another copy on this machine.
          ANDROID_SDK_ROOT = sdk;
          ANDROID_NDK_HOME = "${sdk}/ndk/${ndk}";
          JAVA_HOME = jdk.home;
          # The aapt2 that Gradle downloads does not run under Nix, so use the SDK's.
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildTools}/aapt2";
        } // env);
    in
    {
      devShells.${system} = {
        default = mkDevShell {
          inherit sdkParts;
          rustTargets = [ "aarch64-linux-android" ];
        };

        # Several GB larger, so it is separate. emulator.sh uses it.
        emulator = mkDevShell {
          sdkParts = sdkParts // {
            platformVersions = [ platform emulatorPlatform ];
            includeEmulator = true;
            includeSystemImages = true;
            systemImageTypes = [ "default" ];
            abiVersions = [ "x86_64" ];
          };
          rustTargets = [ "aarch64-linux-android" "x86_64-linux-android" ];
          env = {
            OBELUS_SYSTEM_IMAGE = "system-images;android-${emulatorPlatform};default;x86_64";
            # Nix programs only find graphics drivers by themselves on NixOS, so point to Mesa's.
            __EGL_VENDOR_LIBRARY_DIRS = "${pkgs.mesa}/share/glvnd/egl_vendor.d";
            LIBGL_DRIVERS_PATH = "${pkgs.mesa}/lib/dri";
            GBM_BACKENDS_PATH = "${pkgs.mesa}/lib/gbm";
            VK_ADD_DRIVER_FILES = "${pkgs.mesa}/share/vulkan/icd.d";
          };
        };
      };
    };
}
