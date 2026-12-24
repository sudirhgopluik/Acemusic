from __future__ import annotations

import json
import subprocess
from pathlib import Path
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient

from app.kaggle_cli_runner import KaggleCliRunner
from app.main import app, get_runner
from app.models import LiveServerStartRequest, SongGenerationRequest
from app.script_generator import (
    build_kernel_metadata,
    generate_kaggle_runner_script,
    generate_live_server_script,
    slugify_title,
)


def test_slugify_and_metadata():
    assert slugify_title("Midnight Lo-Fi Beat!") == "midnight-lo-fi-beat"
    assert slugify_title("Hi") == "acemusic-hi"

    req = SongGenerationRequest(
        title="Evening Jazz Piano",
        description="Warm jazz piano, brushed drums, upright bass",
        lyrics="[Intro]\n",
        duration=45,
        seed=42,
        audio_format="mp3",
        generate_abc=True,
        bpm=96,
        keyscale="F major",
        model_dataset_source="demo/acemusic-weights",
    )
    meta = build_kernel_metadata(
        title=req.title,
        username="demo_user",
        slug="evening-jazz-piano",
        model_dataset_source=req.model_dataset_source,
    )
    assert meta["id"] == "demo_user/evening-jazz-piano"
    assert meta["enable_gpu"] == "true"
    assert meta["enable_internet"] == "true"
    assert meta["dataset_sources"] == ["demo/acemusic-weights"]

    script = generate_kaggle_runner_script(req)
    assert "ACE-Music-V1-Flash" in script
    assert "base64.b64decode" in script
    assert "ACEMUSIC_UV" in script
    assert "acemusic" in script
    # Verify generated Python script has valid Python syntax!
    compile(script, "run_acemusic.py", "exec")

    live_script = generate_live_server_script(
        LiveServerStartRequest(accelerator="NvidiaTeslaT4", idle_timeout_minutes=20),
        owner="demo_user",
    )
    assert "KAGGLE_API_V1_TOKEN" in live_script
    assert "DownloadDataset" in live_script
    assert "CreateDatasetVersion" in live_script
    assert "shutdown" in live_script
    compile(live_script, "live_server.py", "exec")


def test_combined_length_limit():
    with pytest.raises(ValueError):
        SongGenerationRequest(
            title="Too Long Song",
            description="a" * 3000,
            lyrics="b" * 1200,
        )


def test_api_generate_status_and_output(tmp_path: Path):
    runner = KaggleCliRunner(workspace_root=tmp_path, kaggle_bin="kaggle")
    app.dependency_overrides[get_runner] = lambda: runner
    client = TestClient(app)

    def fake_subprocess_run(cmd, env=None, text=True, capture_output=True, timeout=300, check=False):
        if cmd[1:3] == ["--version"] or cmd[1] == "--version":
            return subprocess.CompletedProcess(cmd, 0, stdout="Kaggle API 1.7.4\n", stderr="")
        if cmd[1:3] == ["kernels", "list"]:
            return subprocess.CompletedProcess(cmd, 0, stdout="ref,title\ndemo_user/test-kernel,Test\n", stderr="")
        if cmd[1:3] == ["kernels", "push"]:
            return subprocess.CompletedProcess(
                cmd,
                0,
                stdout="Kernel version 1 successfully pushed. Please check progress at https://www.kaggle.com/code/demo_user/sunset-synthwave\n",
                stderr="",
            )
        if cmd[1:3] == ["kernels", "status"]:
            return subprocess.CompletedProcess(
                cmd,
                0,
                stdout='demo_user/sunset-synthwave has status "KernelWorkerStatus.COMPLETE"\n',
                stderr="",
            )
        if cmd[1:3] == ["kernels", "output"]:
            out_dir = Path(cmd[cmd.index("-p") + 1])
            out_dir.mkdir(parents=True, exist_ok=True)
            (out_dir / "Sunset_Synthwave.mp3").write_bytes(b"ID3fake-audio-bytes")
            (out_dir / "song_metadata.json").write_text(json.dumps({"title": "Sunset Synthwave", "bpm": 118}), encoding="utf-8")
            (out_dir / "sunset-synthwave.log").write_text("SUCCESS! Generated audio\n", encoding="utf-8")
            return subprocess.CompletedProcess(cmd, 0, stdout="Output files downloaded\n", stderr="")
        raise AssertionError(f"Unexpected cmd: {cmd}")

    try:
        with patch("subprocess.run", side_effect=fake_subprocess_run):
            health = client.get("/health", headers={"X-Kaggle-Token": "KGAT_testtoken"})
            assert health.status_code == 200
            assert health.json()["authenticated"] is True
            assert health.json()["kaggle_username"] == "demo_user"

            gen = client.post(
                "/api/jobs/generate",
                json={
                    "title": "Sunset Synthwave",
                    "description": "Retrowave synthwave, analog bass, warm pads, 118 BPM",
                    "duration": 60,
                    "audio_format": "mp3",
                    "kaggle_username": "demo_user",
                    "accelerator": "NvidiaTeslaT4",
                },
                headers={"X-Kaggle-Token": "KGAT_testtoken"},
            )
            assert gen.status_code == 200
            gen_data = gen.json()
            assert gen_data["kernel_ref"] == "demo_user/sunset-synthwave"
            assert gen_data["status"] == "QUEUED"

            status = client.get("/api/jobs/demo_user/sunset-synthwave/status")
            assert status.status_code == 200
            assert status.json()["status"] == "COMPLETE"

            out = client.post("/api/jobs/demo_user/sunset-synthwave/output")
            assert out.status_code == 200
            out_data = out.json()
            assert any(f["is_audio"] and f["file_name"] == "Sunset_Synthwave.mp3" for f in out_data["files"])
            assert out_data["metadata"]["bpm"] == 118

            dl = client.get("/api/jobs/demo_user/sunset-synthwave/files/Sunset_Synthwave.mp3")
            assert dl.status_code == 200
            assert dl.content == b"ID3fake-audio-bytes"
    finally:
        app.dependency_overrides.clear()
