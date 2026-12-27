"""
声の入力の部品 (voice_e3.bin・voice_xs3l0.bin・voice_hear_ops.tsv・voice_variants.tsv) を
公式 Windows 版リリース zip から取ってきて models/ に置く。

これらは Git にも tools/ai_assets.json にも入っていない (作者の手元 models/ 前提) ため、
CI でビルドした APK には入らず、音声入力が「準備中」のまま止まっていた (2026-12-27 実機報告)。
公式配布物と同じファイルを、zip と各ファイルの SHA-256 を固定して取り出す。

  python tools/fetch_voice_assets.py

既に同じもの (SHA-256 が一致) があれば何もしない。
"""
import hashlib
import io
import os
import sys
import urllib.request
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
URL = ("https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next"
       "/releases/download/windows-v1.0.1/shunti-IME-windows-1.0.1.zip")
ZIP_SHA256 = "7e19c7e2f323109faaf63492b7d67f763c0dcdb386e05105dde446af6bc98917"
FILES = {
    "voice_e3.bin": "44e9b841437d2aabe7f408c32a43a028e6952e6c474e358ac82b04798aa3eea2",
    "voice_xs3l0.bin": "97794a6c6539cbd6cd0c2a6095affdbc3e902f5f9d2044a4105e08abd34628c0",
    "voice_hear_ops.tsv": "91974d09e9890e28cab20ee97acc1d7b925a25d385b97f4e76b533163fe82441",
    "voice_variants.tsv": "0d306891067745ee75cbe7ad056588c0b5a263709ae1c64596176d841650c767",
}


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def main():
    dest = os.path.join(ROOT, "models")
    os.makedirs(dest, exist_ok=True)
    missing = []
    for name, want in FILES.items():
        path = os.path.join(dest, name)
        if os.path.exists(path):
            with open(path, "rb") as f:
                if sha256_bytes(f.read()) == want:
                    print(f"{name}: 最新")
                    continue
        missing.append(name)
    if not missing:
        return
    print(f"公式 Windows 版 zip を取得中 ({missing}) ...", flush=True)
    with urllib.request.urlopen(URL) as r:
        blob = r.read()
    if sha256_bytes(blob) != ZIP_SHA256:
        print("zip の SHA-256 が合わない (取得失敗)", file=sys.stderr)
        sys.exit(1)
    z = zipfile.ZipFile(io.BytesIO(blob))
    ok = True
    for name in missing:
        entry = next((i for i in z.infolist() if i.filename.replace("\\", "/").endswith("/" + name)), None)
        if entry is None:
            print(f"{name}: zip の中に無い", file=sys.stderr)
            ok = False
            continue
        data = z.read(entry.filename)
        if sha256_bytes(data) != FILES[name]:
            print(f"{name}: SHA-256 が合わない (取得失敗)", file=sys.stderr)
            ok = False
            continue
        tmp = os.path.join(dest, name + ".part")
        with open(tmp, "wb") as f:
            f.write(data)
        os.replace(tmp, os.path.join(dest, name))
        print(f"{name}: OK ({len(data) / 1e6:.1f}MB)")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
