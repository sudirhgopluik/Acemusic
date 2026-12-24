from __future__ import annotations

from typing import Literal, Optional
from pydantic import BaseModel, Field, field_validator


AudioFormat = Literal["mp3", "flac", "wav"]
PrecisionOption = Literal["auto", "int4", "int8", "bf16"]
AcceleratorOption = Literal[
    "NvidiaTeslaT4",
    "NvidiaL4",
    "NvidiaTeslaA100",
    "NvidiaL4X1",
]


class SongGenerationRequest(BaseModel):
    title: str = Field(..., min_length=5, max_length=80, description="Song / Kaggle kernel title (min 5 chars)")
    description: str = Field(..., min_length=3, max_length=4096, description="Musical style, instruments, mood, vocal")
    lyrics: str = Field(default="", max_length=4096, description="Optional lyrics with section tags like [Verse], [Chorus]")
    duration: Optional[int] = Field(default=None, ge=10, le=600, description="Target duration in seconds (None = auto)")
    seed: Optional[int] = Field(default=None, ge=0, description="Optional deterministic seed")
    audio_format: AudioFormat = Field(default="mp3")
    generate_abc: bool = Field(default=False, description="Pass --abc to generate ABC musical score")
    bpm: Optional[int] = Field(default=None, ge=40, le=240)
    keyscale: Optional[str] = Field(default=None, max_length=32)
    timesignature: Optional[int] = Field(default=None, ge=2, le=12)
    language: Optional[str] = Field(default=None, max_length=16)
    accelerator: AcceleratorOption = Field(default="NvidiaTeslaT4")
    precision: PrecisionOption = Field(default="auto")
    staged_low_vram: bool = Field(default=False, description="Use --staged / ACEMUSIC_LOW_VRAM=1 for tight VRAM")
    loop_depth: int = Field(default=2, ge=1, le=3)
    whole_song: bool = Field(default=False)
    kaggle_username: Optional[str] = Field(default=None, description="Override Kaggle username for kernel slug")
    kernel_slug: Optional[str] = Field(default=None, description="Custom Kaggle kernel slug (optional)")
    is_private: bool = Field(default=True)
    model_dataset_source: Optional[str] = Field(
        default=None,
        description="Optional Kaggle dataset slug (owner/dataset) caching ACE-Music weights",
    )

    @field_validator("lyrics")
    @classmethod
    def check_combined_length(cls, lyrics: str, info):
        description = info.data.get("description", "")
        if len(description) + len(lyrics) > 4096:
            raise ValueError("Combined description and lyrics length must not exceed 4,096 characters (ACE-Music limit).")
        return lyrics


class KaggleJobSubmissionResponse(BaseModel):
    job_id: str
    kernel_ref: str
    kernel_url: str
    title: str
    status: str
    accelerator: str
    cli_output: str


class KaggleJobStatusResponse(BaseModel):
    kernel_ref: str
    status: str
    failure_message: Optional[str] = None
    raw_output: str = ""


class OutputFileItem(BaseModel):
    file_name: str
    size_bytes: int
    download_url: str
    is_audio: bool


class KaggleJobOutputResponse(BaseModel):
    kernel_ref: str
    files: list[OutputFileItem]
    log_preview: Optional[str] = None
    metadata: Optional[dict] = None


class KaggleHealthResponse(BaseModel):
    ok: bool
    kaggle_cli_available: bool
    kaggle_cli_version: Optional[str] = None
    authenticated: bool
    kaggle_username: Optional[str] = None
    message: str


class LiveServerStartRequest(BaseModel):
    accelerator: AcceleratorOption = Field(default="NvidiaTeslaT4")
    precision: PrecisionOption = Field(default="auto")
    staged_low_vram: bool = Field(default=False)
    loop_depth: int = Field(default=2, ge=1, le=3)
    idle_timeout_minutes: int = Field(default=30, ge=5, le=240)
    poll_interval_seconds: int = Field(default=6, ge=4, le=30)
    kaggle_username: Optional[str] = Field(default=None)
    is_private: bool = Field(default=True)
    model_dataset_source: Optional[str] = Field(default=None)


class LiveServerStatusResponse(BaseModel):
    kernel_ref: str
    kernel_status: str
    server_state: str
    gpu: Optional[str] = None
    active_job_id: Optional[str] = None
    active_job_title: Optional[str] = None
    heartbeat_at: Optional[int] = None
    message: str = ""
    completed_jobs: dict = Field(default_factory=dict)


class LiveEnqueueResponse(BaseModel):
    job_id: str
    queue_dataset: str
    outbox_dataset: str
    status: str
    message: str

