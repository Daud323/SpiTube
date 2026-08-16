"""
SpiTube Server v2.1 — с проксированием потока (обход 403)
"""

from fastapi import FastAPI, Query, HTTPException
from fastapi.responses import StreamingResponse, JSONResponse
from fastapi.middleware.cors import CORSMiddleware
import yt_dlp
import os
import uuid
import threading
import time
from collections import deque
from typing import Dict
import logging
import httpx

# ==================== Настройки ====================
DOWNLOAD_FOLDER = "/opt/videos"
os.makedirs(DOWNLOAD_FOLDER, exist_ok=True)

STREAM_CACHE_TTL = 300  # секунд

app = FastAPI(title="SpiTube API", version="2.1")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

logging.basicConfig(level=logging.INFO, format="[%(asctime)s] %(message)s", datefmt="%H:%M:%S")
logger = logging.getLogger("spitube")

def log(msg: str):
    logger.info(msg)

log("SpiTube Server v2.1 (proxy) запущен")

# Кэш: id → {youtube_url, title, expires, ...}
stream_cache: Dict[str, dict] = {}
cache_lock = threading.Lock()


def extract_stream_url(youtube_url: str, prefer_audio: bool = False, max_height: int = 480) -> dict:
    ydl_opts = {
    "quiet": True,
    "no_warnings": True,
    "skip_download": True,
    "extractor_args": {
        "youtube": {
            "player_client": ["android", "web"],
        }
    },
    # Самый стабильный progressive формат
    "format": "18/best[height<=360][ext=mp4]/best[ext=mp4]/bestaudio/best",
}

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(youtube_url, download=False)

            if not info:
                raise Exception("Не удалось получить информацию о видео")

            play_url = info.get("url")

            if not play_url:
                formats = info.get("formats") or []
                # Берём первый попавшийся нормальный progressive или audio
                for f in formats:
                    if f.get("url") and f.get("acodec") not in (None, "none"):
                        play_url = f.get("url")
                        break

            if not play_url:
                raise Exception("Не найдена ссылка на поток")

            return {
                "youtube_url": play_url,
                "title": info.get("title") or "Unknown",
                "duration": info.get("duration"),
                "is_audio": prefer_audio,
            }

    except Exception as e:
        log(f"Ошибка extract_stream_url: {e}")
        raise

@app.get("/stream")
async def get_stream(
    url: str = Query(...),
    audio_only: bool = Query(True),
    max_height: int = Query(480),
):
    if not url or "http" not in url:
        raise HTTPException(400, "Нужна валидная ссылка")

    try:
        start = time.time()
        result = extract_stream_url(url, prefer_audio=audio_only, max_height=max_height)
        elapsed = round((time.time() - start) * 1000)

        stream_id = uuid.uuid4().hex[:12]

        with cache_lock:
            stream_cache[stream_id] = {
            "id": stream_id,
            "youtube_url": result["youtube_url"],
            "title": result.get("title", "Unknown"),
            "duration": result.get("duration"),
            "is_audio": result.get("is_audio", False),
            "expires": time.time() + STREAM_CACHE_TTL,
        }

        log(f"STREAM OK ({elapsed} ms) → {result.get('title', '')[:60]}")

        return {
            "status": "ready",
            "play_url": f"http://109.69.61.232:8000/proxy/{stream_id}",
            "title": result.get("title", "Unknown"),
            "duration": result.get("duration"),
            "is_audio": result.get("is_audio", True),
            "cached": False,
            "extract_ms": elapsed,
        }

    except Exception as e:
        log(f"STREAM ERROR: {e}")
        raise HTTPException(500, f"Не удалось получить поток: {str(e)[:200]}")


@app.get("/proxy/{stream_id}")
async def proxy_stream(stream_id: str):
    with cache_lock:
        data = stream_cache.get(stream_id)

    if not data:
        log(f"PROXY 404 — нет в кэше: {stream_id}")
        raise HTTPException(404, "Ссылка не найдена")

    if data.get("expires", 0) < time.time():
        log(f"PROXY 404 — ссылка устарела: {stream_id}")
        raise HTTPException(404, "Ссылка устарела")

    youtube_url = data.get("youtube_url")
    if not youtube_url:
        log(f"PROXY 500 — нет youtube_url в кэше: {stream_id}")
        raise HTTPException(500, "Ошибка данных потока")

    log(f"PROXY → {data.get('title', '')[:40]}")

    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Referer": "https://www.youtube.com/",
        "Origin": "https://www.youtube.com",
        "Accept": "*/*",
        "Accept-Encoding": "identity",
    }

    async def stream_generator():
        async with httpx.AsyncClient(
            follow_redirects=True,
            timeout=httpx.Timeout(60.0, connect=15.0),
        ) as client:
            try:
                async with client.stream("GET", youtube_url, headers=headers) as response:
                    if response.status_code >= 400:
                        log(f"YouTube вернул {response.status_code}")
                        return
                    async for chunk in response.aiter_bytes(chunk_size=64 * 1024):
                        yield chunk
            except Exception as e:
                log(f"Ошибка прокси: {e}")

    return StreamingResponse(
        stream_generator(),
        media_type="video/mp4",
        headers={
            "Accept-Ranges": "bytes",
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
        }
    )

@app.get("/health")
async def health():
    return {"status": "ok", "version": "2.1-proxy", "cache_size": len(stream_cache)}


def cache_cleaner():
    while True:
        time.sleep(60)
        now = time.time()
        with cache_lock:
            expired = [k for k, v in stream_cache.items() if isinstance(v, dict) and v.get("expires", 0) < now]
            for k in expired:
                del stream_cache[k]
            if expired:
                log(f"Очищено из кэша: {len(expired)}")


threading.Thread(target=cache_cleaner, daemon=True).start()
