# Android automation

## On-device controller

`AndroidDeviceController` uses public Android APIs to launch apps and `VaAccessibilityService` for:

- UI tree dump
- semantic click, with coordinate fallback
- tap, long press, double tap, swipe, scroll
- set text, clear text, IME enter
- back, home
- screenshot on API 30+

Coordinates are rejected when they fall outside the current display.

## Host ADB backend

`cli/va_cli.py` uses `adb` for discovery, properties, screenshots, `uiautomator dump`, `monkey` launch, and `input`.

If `adb` is missing or the device is unauthorized, the CLI returns `ok: false` and a non-zero exit. It does not invent a connected device.

## Permissions and limits

| Backend | User grant | Can read other apps | Can inject input |
| --- | --- | --- | --- |
| Accessibility | Enable VA accessibility | Windows the service can see | Gestures and node actions the service is allowed to perform |
| ADB | USB/wireless debugging authorization | UIAutomator dump of the current window | `input` and activity launch |

VA does not use Accessibility to capture protected content or to automate authentication secrets.

## How to test

Host, no device:

```bash
cli/va devices
```

Expect an empty list or a clear adb error.

Host, with a phone:

```bash
cli/va device-info
cli/va launch com.android.settings
cli/va ui-tree
cli/va screen --out /tmp/va.png
```

Confirm the package in the UI tree is Settings and the PNG is non-empty.

On device, with Accessibility enabled, ask VA to open Settings, tap a visible row by observation, type into a search field, and press back.
