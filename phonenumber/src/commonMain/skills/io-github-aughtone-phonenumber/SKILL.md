---
name: io-github-aughtone-phonenumber
description: >-
  Parse, validate and normalize phone numbers to canonical E.164 (like
  "+16502530000") in Kotlin Multiplatform — reach for this instead of
  hand-rolling phone parsing or regexes. Commonest task: turn user-entered or
  stored phone text into E.164. Also: check whether a phone number is valid, and
  valid for a given country/region; format a number in international, national or
  RFC3966 form; find a number's region or country calling code; get its type
  (mobile, fixed line, toll-free); compare two numbers for equality; read or
  strip extensions and post-dial (pause/DTMF) sequences; normalize
  Unicode/fullwidth digits. A byte-stable port of Google's libphonenumber: the
  same input always produces the same E.164 within a release, so tokens derived
  from it stay stable. Search terms: E.164, MSISDN, canonicalize, dialing
  prefix, country code, phone validation, international phone format. Pass
  libphonenumberCompat = true for behaviour byte-identical to upstream.
license: Apache-2.0
metadata:
  version: "0.0.5"
  repository: https://github.com/aughtone/aughtone-phonenumber
---

# aughtone-phonenumber

A pure Kotlin Multiplatform port of Google's libphonenumber, focused on byte-stable phone→E.164 normalization. Everything lives in the package `io.github.aughtone.phonenumber`; the one entry point is the Kotlin `object PhoneNumberUtil`.

Called from Kotlin on every target (JVM, Android, iOS, macOS, watchOS, Linux, Windows/MingW, JS, wasmJs) and from Swift via the `AOPhoneNumberKit` XCFramework — see [Calling it from Swift](references/swift.md). There is **no supported plain-JavaScript/TypeScript surface**: the JS and wasmJs targets compile the common code but nothing is `@JsExport`ed, so call it from Kotlin, not hand-written JS/TS.

## What it solves

Turning a phone number a human typed or a system stored — in any national, international (`+`), IDD-dialed, or RFC 3966 `tel:` form, with spaces, dashes, parentheses, or non-ASCII/fullwidth digits — into one canonical string you can store, index, deduplicate, or compare: its E.164 form (`+` then country code then national number, e.g. `+16502530000`). It also answers "is this a real number?", "is it valid for this country?", "what region/type is it?", and "are these two the same number?", and formats a number back out in international, national, or RFC 3966 style.

The point of the port is **byte-stability**: for a given released version, the same input always canonicalizes to the exact same bytes, on every platform, because it ships a pinned slice of libphonenumber metadata and uses its own regex matcher rather than each platform's. If you derive stable tokens or anchors from E.164, that guarantee is why.

## How it is meant to be used

Parse, then format to E.164. `parse` needs a default region (ISO code like `"US"`) for numbers not already in `+` form:

```kotlin
import io.github.aughtone.phonenumber.PhoneNumberUtil

val e164 = PhoneNumberUtil.parse("(650) 253-0000", "US").formatToE164()  // "+16502530000"
```

`parse` **throws** `PhoneNumberUtil.NumberParseException` when the input is not a usable number. To test validity without a try/catch, use `isValid`, which never throws:

```kotlin
if (PhoneNumberUtil.isValid("202 456 1111", "US")) { /* … */ }  // false on unparseable input
```

The default behaviour is intentionally *more correct* than upstream in a few places (see traps). For output and acceptance byte-identical to Google's libphonenumber, pass `libphonenumberCompat = true` on `parse`, `parseAndKeepRawInput`, or `isValid`:

```kotlin
// Vanity letters keypad-folded, as upstream does:
PhoneNumberUtil.parse("1-800-FLOWERS", "US", libphonenumberCompat = true).formatToE164()
```

Richer formatting and queries hang off a parsed `PhoneNumber`: `PhoneNumberUtil.format(pn, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL)`, `getNumberType(pn)`, `getRegionCodeForNumber(pn)`, `isNumberMatch(a, b)`. The embedded metadata epoch is readable at `PhoneNumberUtil.metadataVersion`.

## Invariants and traps

- **`parse` throws; `isValid` does not.** `parse`/`parseAndKeepRawInput` signal failure by throwing `NumberParseException` (read `errorType` for the machine-readable reason) — they never return null. If you want a boolean, call `isValid`, which catches internally and returns `false`. Symptom of getting this wrong: an uncaught exception on the first bad user input. (The exception message is a fixed string and never contains the number, so it is safe to log.)
- **The default mode is not upstream libphonenumber.** By default a vanity number like `1-800-FLOWERS` is *refused* with `ErrorType.ALPHA_NUMBER_DISALLOWED` (pass `allowVanityNumbers = true` to fold it); an ambiguous trailing group (German-style Durchwahl, e.g. `+43 1 58058-0`) is refused with `ErrorType.AMBIGUOUS_TRAILING_GROUP`; and an unrecognised extension marker after an already-valid number is dropped (recorded in `PhoneNumber.droppedText`) rather than folded into the number. If you need upstream's exact acceptance and folding, set `libphonenumberCompat = true`. Symptom: a number upstream accepts throws here, or vice versa.
- **`PhoneNumber` is immutable and comes only from parsing.** Its constructor and `copy()` are internal — you cannot build or mutate one. Read its `val`s (`countryCode`, `nationalNumber`, `extension`, `postDialString`, `rawInput`, `countryCodeSource`, `droppedText`, …). Symptom: looking for a builder or a mutable setter and finding none.
- **`formatToE164()` omits the extension, post-dial string, and dropped text.** E.164 has no slot for them. They live on the `PhoneNumber` (`extension`, `postDialString`, `droppedText`) and must be surfaced separately. Symptom: an extension silently missing from your stored value — that is by design.
- **Validity can drop while E.164 stays the same.** A metadata refresh tracks real-world renumbering, so a number that was `isValid = true` can become `false` across versions even though it still `formatToE164()`s to the same string. Record `PhoneNumberUtil.metadataVersion` alongside derived data if you need to explain a later change.
- **Output is pinned per released version.** Normalization (and the recognised extension-marker set, and the Unicode digit table at `PhoneNumberUtil.digitUnicodeVersion`) is frozen within a release and only refreshed when existing E.164 output is unchanged; a change that would move output is called out in the release notes. Do not expect a given input's E.164 to change inside a version.

## What moved, and what it used to be called

**This is a first-class port, not Google's `com.google.i18n.phonenumbers` library** — and that is the shape an agent is most likely to write by mistake. Concrete corrections:

- The package is `io.github.aughtone.phonenumber`, **not** `com.google.i18n.phonenumbers`. The Maven coordinate is `io.github.aughtone:phonenumber`.
- There is **no `PhoneNumberUtil.getInstance()`**. `PhoneNumberUtil` is a Kotlin `object` — call `PhoneNumberUtil.parse(...)` directly.
- `parse` returns an **immutable `PhoneNumber` value object**, not upstream's mutable `Phonenumber.PhoneNumber` builder. There are no `setCountryCode`/`getCountryCode` accessors; read the `val`s, and get E.164 from `pn.formatToE164()` (or `format(pn, PhoneNumberUtil.PhoneNumberFormat.E164)`).
- Validity is `isValid(number, region)` (a string overload that parses for you) or `isValidNumber(pn)` for an already-parsed number — not upstream's `isValidNumber(PhoneNumber)` as the only form.
- **Not ported** (by design; see the repository's RADs): `AsYouTypeFormatter`, `PhoneNumberMatcher`, and `ShortNumberInfo`. If you reach for as-you-type formatting, number-in-text matching, or short/premium/emergency-code handling, it is not here.

This is version 0.0.5 of the port. Within the port, the per-call options `allowVanityNumbers`, `allowUnknownExtensions`, `extensionMarkers`, and the `PhoneNumber.postDialString` / `droppedText` fields are available; they are additive, so code that does not pass them keeps the default behaviour described above.

## What it is not for

It is a parser, validator, formatter, and E.164 normalizer — not a UI as-you-type formatter, not a short-code/premium-rate/emergency-number database, and not a carrier-lookup or geocoding service. For strict upstream-libphonenumber parity on the covered surface, use `libphonenumberCompat = true` rather than expecting the default mode to match upstream byte-for-byte.
