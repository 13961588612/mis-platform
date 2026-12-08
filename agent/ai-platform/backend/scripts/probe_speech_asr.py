"""探测 Copilot 语音转写真实上游是否可用。

链路与线上一致：``transcribe_audio`` → ``SPEECH_ASR_*`` 或 ``QWEN_*``
（当前默认 LiteLLM ``/chat/completions`` + ``qwen3-asr-flash``）。

用法（在 backend 目录）：

    .venv/Scripts/python.exe scripts/probe_speech_asr.py
    .venv/Scripts/python.exe scripts/probe_speech_asr.py --wav D:\\tmp\\voice.wav
"""

from __future__ import annotations

import argparse
import asyncio
import math
import os
import struct
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

# 保证 ``src`` 可导入
_BACKEND = Path(__file__).resolve().parents[1]
if str(_BACKEND) not in sys.path:
    sys.path.insert(0, str(_BACKEND))


def _pcm_wav_bytes(seconds: float = 1.2, rate: int = 16000) -> bytes:
    n = int(rate * seconds)
    buf = bytearray()
    for i in range(n):
        # 440Hz，仅验证上游是否收包；不一定能听出汉字
        sample = int(6000 * math.sin(2 * math.pi * 440 * i / rate))
        buf += struct.pack("<h", sample)
    out = tempfile.NamedTemporaryFile(suffix=".wav", delete=False)
    try:
        with wave.open(out.name, "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(rate)
            wf.writeframes(bytes(buf))
        return Path(out.name).read_bytes()
    finally:
        Path(out.name).unlink(missing_ok=True)


def _sapi_wav_bytes(text: str) -> bytes | None:
    """Windows 系统 TTS → wav，便于看 ASR 是否真能出字。"""
    if sys.platform != "win32":
        return None
    fd, raw_path = tempfile.mkstemp(suffix=".wav")
    os.close(fd)
    tmp = Path(raw_path)
    ps = f"""
Add-Type -AssemblyName System.Speech
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$s.SetOutputToWaveFile('{str(tmp).replace("'", "''")}')
$s.Speak('{text.replace("'", "''")}')
$s.Dispose()
"""
    try:
        r = subprocess.run(
            ["powershell", "-NoProfile", "-Command", ps],
            capture_output=True,
            text=True,
            timeout=30,
            check=False,
        )
        if r.returncode != 0 or not tmp.is_file() or tmp.stat().st_size < 100:
            return None
        return tmp.read_bytes()
    except (OSError, subprocess.TimeoutExpired):
        return None
    finally:
        tmp.unlink(missing_ok=True)


def _print_route() -> None:
    from src.config import get_settings

    s = get_settings()
    endpoint = (s.SPEECH_ASR_ENDPOINT or "").strip() or s.QWEN_API_ENDPOINT
    key = (s.SPEECH_ASR_API_KEY or "").strip() or (s.QWEN_API_KEY or "").strip()
    print("=== Copilot ASR 配置（不打印密钥）===")
    print(f"model     : {s.SPEECH_ASR_MODEL}")
    print(f"endpoint  : {endpoint}")
    print(f"key set   : {'yes' if key and not key.startswith('your-') else 'NO'}")
    print(f"speech ep : {(s.SPEECH_ASR_ENDPOINT or '').strip() or '(reuse QWEN_API_ENDPOINT)'}")
    print(f"proxy     : enabled={s.OUTBOUND_PROXY_ENABLED}")
    print()


async def _run(wav: bytes, filename: str) -> int:
    from src.speech.transcribe import transcribe_audio
    from src.utils.exceptions import SpeechTranscribeError

    print(f"audio     : {filename} {len(wav)} bytes")
    try:
        out = await transcribe_audio(
            wav,
            content_type="audio/wav",
            filename=filename,
            user_id="probe",
            duration_ms=1200,
        )
    except SpeechTranscribeError as exc:
        print(f"FAIL code={exc.code} {exc.message}")
        return 2
    except Exception as exc:  # noqa: BLE001
        print(f"FAIL {type(exc).__name__}: {exc}")
        return 3
    print(f"OK text   : {out.get('text')!r}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="探测 Copilot ASR 上游")
    parser.add_argument("--wav", type=Path, help="已有 wav/webm 文件；默认现场合成")
    parser.add_argument("--text", default="测试闭店退券", help="SAPI 朗读内容")
    args = parser.parse_args()

    _print_route()
    if args.wav:
        data = args.wav.read_bytes()
        name = args.wav.name
        source = "file"
    else:
        data = _sapi_wav_bytes(args.text) or b""
        if data:
            name = "sapi.wav"
            source = "windows-sapi"
        else:
            data = _pcm_wav_bytes()
            name = "tone.wav"
            source = "pcm-tone (may not recognize speech)"
    print(f"source    : {source}")
    return asyncio.run(_run(data, name))


if __name__ == "__main__":
    raise SystemExit(main())
