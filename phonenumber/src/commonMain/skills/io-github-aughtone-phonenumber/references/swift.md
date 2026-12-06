# Calling it from Swift

The library ships to Swift as the `AOPhoneNumberKit` XCFramework (Swift Package Manager; the package's product is `AOPhoneNumberKit`). What follows is what a Swift caller cannot see from the symbols alone. Measured against the Kotlin toolchain this release builds with (2.5.0); Kotlin/Native's Objective-C export can shift between toolchain versions.

```swift
import AOPhoneNumberKit

let e164 = PhoneNumberUtil.shared.formatToE164(
    PhoneNumberUtil.shared.parse(
        number: "(650) 253-0000", defaultRegion: "US",
        libphonenumberCompat: false, allowVanityNumbers: false,
        allowUnknownExtensions: false, extensionMarkers: nil
    )
)
```

- **`PhoneNumberUtil` is a Kotlin `object`**, so there is no constructor — reach the single instance through `PhoneNumberUtil.shared`.
- **`parse` can crash the process in Swift.** Kotlin's `parse` / `parseAndKeepRawInput` throw `NumberParseException`, but the exported declarations carry no `@Throws`, so a thrown exception is an unrecoverable Objective-C exception that terminates the app — it does **not** arrive as a Swift `Error` you can `catch`. Guard first with `isValid(number:defaultRegion:…)` (which never throws and returns a `Bool`), and only call `parse` on input you have already accepted. There is no non-throwing `parse` overload that returns the `PhoneNumber`.
- **Default arguments do not survive the export.** Every optional parameter must be supplied at the call site: `libphonenumberCompat`, `allowVanityNumbers`, `allowUnknownExtensions`, and `extensionMarkers` (pass `nil`). Omitting them does not compile — Swift sees no defaults.
- **Nested Kotlin types are flattened with the enclosing name.** The enums and the exception become `PhoneNumberUtilPhoneNumberFormat`, `PhoneNumberUtilPhoneNumberType`, `PhoneNumberUtilMatchType`, `PhoneNumberUtilValidationResult`, `PhoneNumberUtilErrorType`, and `PhoneNumberUtilNumberParseException`. The value object stays `PhoneNumber`.
- **`PhoneNumber` is read-only** — its properties (`countryCode`, `nationalNumber`, `extension`, `postDialString`, `rawInput`, `countryCodeSource`, `droppedText`) are get-only, and `formatToE164()` is a method on it. There is no initializer; instances come only from `parse`.
- **Swift developers never receive this skill.** They get the XCFramework, not the sources jar — the only guidance that reaches them is the doc comment Kotlin writes into the generated Objective-C header. The throwing-crashes-the-process trap above in particular should also live in the doc comments on `parse` and `parseAndKeepRawInput`; that is a change to the source, outside this skill's directory, so raise it with the maintainer.
