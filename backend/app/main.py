from __future__ import annotations

from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse

from .kaggle_cli_runner import KaggleAuthOverride, KaggleCliError, KaggleCliRunner
from .models import (
    KaggleHealthResponse,
    KaggleJobOutputResponse,
    KaggleJobStatusResponse,
    KaggleJobSubmissionResponse,
    LiveEnqueueResponse,
    LiveServerStartRequest,
    LiveServerStatusResponse,
    SongGenerationRequest,
)
from .script_generator import generate_kaggle_runner_script, generate_live_server_script

app = FastAPI(
    title="ACE-Music V1 Flash — Kaggle CLI Backend",
    version="0.1.0",
    description="Bridge API driving Kaggle GPU kernels via Kaggle/kaggle-cli to generate songs with ACE-Music-V1-Flash.",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

_runner = KaggleCliRunner()


def get_runner() -> KaggleCliRunner:
    return _runner


def extract_auth(
    x_kaggle_token: Optional[str] = Header(default=None),
    x_kaggle_username: Optional[str] = Header(default=None),
    x_kaggle_key: Optional[str] = Header(default=None),
) -> Optional[KaggleAuthOverride]:
    if x_kaggle_token or (x_kaggle_username and x_kaggle_key):
        return KaggleAuthOverride(
            api_token=x_kaggle_token,
            username=x_kaggle_username,
            api_key=x_kaggle_key,
        )
    return None


@app.get("/health", response_model=KaggleHealthResponse)
def health(
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> KaggleHealthResponse:
    return runner.check_health(auth=auth)


@app.post("/api/preview-script")
def preview_script(payload: SongGenerationRequest) -> dict:
    return {
        "title": payload.title,
        "script": generate_kaggle_runner_script(payload),
    }


@app.post("/api/jobs/generate", response_model=KaggleJobSubmissionResponse)
def generate_song(
    payload: SongGenerationRequest,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> KaggleJobSubmissionResponse:
    try:
        return runner.submit_song_job(payload, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/jobs/{owner}/{slug}/status", response_model=KaggleJobStatusResponse)
def job_status(
    owner: str,
    slug: str,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> KaggleJobStatusResponse:
    try:
        return runner.get_job_status(f"{owner}/{slug}", auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.post("/api/jobs/{owner}/{slug}/output", response_model=KaggleJobOutputResponse)
def fetch_job_output(
    owner: str,
    slug: str,
    request: Request,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> KaggleJobOutputResponse:
    try:
        base_url = str(request.base_url).rstrip("/")
        return runner.fetch_job_output(owner=owner, slug=slug, base_url=base_url, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/jobs/{owner}/{slug}/files/{filename}")
def download_output_file(
    owner: str,
    slug: str,
    filename: str,
    runner: KaggleCliRunner = Depends(get_runner),
):
    try:
        file_path = runner.resolve_output_file(owner, slug, filename)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    return FileResponse(path=str(file_path), filename=file_path.name)


@app.post("/api/live/start", response_model=KaggleJobSubmissionResponse)
def start_live_server(
    payload: LiveServerStartRequest,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> KaggleJobSubmissionResponse:
    try:
        return runner.start_live_server(payload, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/live/status", response_model=LiveServerStatusResponse)
def live_server_status(
    username: Optional[str] = None,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> LiveServerStatusResponse:
    try:
        return runner.get_live_server_status(username=username, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.post("/api/live/enqueue", response_model=LiveEnqueueResponse)
def enqueue_live_song(
    payload: SongGenerationRequest,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> LiveEnqueueResponse:
    try:
        return runner.enqueue_live_song(payload, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.post("/api/live/stop")
def stop_live_server(
    username: Optional[str] = None,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
) -> dict:
    try:
        return runner.stop_live_server(username=username, auth=auth)
    except KaggleCliError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/live/files/{owner}/{filename}")
def download_live_outbox_file(
    owner: str,
    filename: str,
    auth: Optional[KaggleAuthOverride] = Depends(extract_auth),
    runner: KaggleCliRunner = Depends(get_runner),
):
    try:
        file_path = runner.download_live_outbox_file(owner=owner, filename=filename, auth=auth)
    except FileNotFoundError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    return FileResponse(path=str(file_path), filename=file_path.name)

