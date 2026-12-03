"""实打 ASR 上游（默认跳过）。SPEECH_ASR_LIVE=1 时走与线上相同的 transcribe_audio。"""

from __future__ import annotations

import math
import os
import struct
import wave
from pathlib import Path

import pytest

from src.speech.transcribe import transcribe_audio
from src.utils.exceptions import SpeechTranscribeError

pytestmark = pytest.mark.skipif(
    os.environ.get("SPEECH_ASR_LIVE") != "1",
    reason="set SPEECH_ASR_LIVE=1 to hit real ASR",
)


def _tone_wav(seconds: float = 0.8, rate: int = 16000) -> bytes:
    n = int(rate * seconds)
    frames = b"".join(
        struct.pack("<h", int(5000 * math.sin(2 * math.pi * 440 * i / rate))) for i in range(n)
    )
    path = Path(__file__).with_name("_live_asr_tone.wav")
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(rate)
        wf.writeframes(frames)
    try:
        return path.read_bytes()
    finally:
        path.unlink(missing_ok=True)


@pytest.mark.asyncio
async def test_live_asr_endpoint_accepts_wav() -> None:
    """不断言识别出汉字：上游 4xx/5xx 即失败；空文本也算通路通但模型未出字。"""
    wav = _tone_wav()
    try:
        out = await transcribe_audio(
            wav,
            content_type="audio/wav",
            filename="tone.wav",
            user_id="live-test",
            duration_ms=800,
        )
    except SpeechTranscribeError as exc:
        if "没有识别到文字" in exc.message:
            return
        pytest.fail(f"ASR 上游不可用: {exc.message}")
    assert isinstance(out.get("text"), str)
    assert out["text"].strip()
