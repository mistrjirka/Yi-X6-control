# Camera protocol implementation policy

The original iSmart DV APK is a reference for interoperability only.
The app must not distribute or depend on the vendor APK, iCatch SDK,
proprietary Java/native code, decompiled source, resources, or firmware.

Implement camera communication independently using protocol specifications,
observed message formats and behavior, and original source code. Protocol
numbers and observed responses are interface facts, not a source-code library.
Do not translate decompiled functions into application code.

Use only reviewed open-source third-party dependencies. Update dependency
pins and license notices deliberately when upgrading them. Keep research
materials outside src, assets, and the APK build inputs. The Android SDK is
a build tool and Android's platform APIs are provided by the operating system.

The current runtime dependencies are VideoLAN LibVLC Android 3.6.5,
AndroidX, and the LLVM C++ runtime shipped with LibVLC. The project already
contains LibVLC license and attribution notices. A full third-party license
compliance review remains necessary before a public distribution.

scripts/check_release_inputs.py checks pinned dependency bytes, source-tree
file types, allowed assets, and final APK library names. It also checks for
known vendor class identifiers. These checks are a regression guard, not a
proof of code provenance or a formal legal clean-room certification.

No proprietary SDK will be added to implement the Lamax X6. Unsupported
operations will remain explicitly unverified rather than falling back to
vendor libraries.
