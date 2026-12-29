# حرف (Harf) — تایپ صوتی فارسی آفلاین برای اندروید

حرف کار Wispr Flow را برای زبان فارسی و کاملاً آفلاین انجام می‌دهد: کنار هر کادر متنی در هر برنامه یک گوی شناور ظاهر می‌شود؛ لمسش کنید، حرف بزنید و متن همان‌جا نوشته می‌شود.

- موتور: [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) از Telegram Messenger (مدل `fa`، ‏WER ۵٫۵٪ روی FLEURS)
- کتابخانه: [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) (Rust، C API)
- بدون مجوز اینترنت؛ هیچ صدایی از گوشی خارج نمی‌شود.

## ساختار
- `HarfAccessibilityService` — تشخیص کادر متنی فعال در همهٔ برنامه‌ها، نمایش گوی و نوشتن متن (ACTION_SET_TEXT یا Paste)
- `BubbleOverlay` / `OrbView` — گوی شناور با افکت «شفق» واکنش‌گرا به صدا، کشیدن، چسبیدن به لبه، رهاکردن روی ✕
- `HarfIme` — صفحه‌کلید صوتی اختیاری
- `Dictation` — میکروفون ۱۶kHz → جلسهٔ زندهٔ tinyasr (متن لحظه‌ای) → پاس نهایی با beam=4
- `native/harf_jni.c` — پل JNI؛ `native/build_native.sh` کتابخانه را می‌سازد

## ساخت
1. `git clone https://github.com/dkaraush/tinyasr` کنار این پوشه
2. `rustup target add aarch64-linux-android` و NDK r27
3. `cd native && ./build_native.sh`
4. مدل‌ها را در `app/src/main/assets/models/` بگذارید: `fa.tzf.gz`، `silero_vad.onnx.gz`، `tinypar.tpar.gz`
5. `./gradlew assembleRelease`

## مجوز
GPL-3.0-or-later، مثل TinyASR. فونت وزیرمتن تحت OFL.
# harf
