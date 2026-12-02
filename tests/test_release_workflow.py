from pathlib import Path
import re
import yaml

ROOT = Path(__file__).resolve().parents[1]


def test_candidate_web_and_android_versions_are_coordinated():
    config = yaml.load((ROOT / "nextdo/config.yaml").read_text(), Loader=yaml.BaseLoader)
    gradle = (ROOT / "android/app/build.gradle.kts").read_text()
    version = re.search(r'versionName\\s*=\\s*"([^"]+)"', gradle).group(1)
    code = re.search(r'versionCode\\s*=\\s*(\\d+)', gradle).group(1)

    assert config["version"] == "0.2.28"
    assert version == "0.2.20"
    assert code == "35"


def test_signed_android_release_has_nonpublishing_preflight_and_sha_gate():
    workflow = yaml.load(
        (ROOT / ".github/workflows/android-release.yml").read_text(),
        Loader=yaml.BaseLoader,
    )
    dispatch = workflow["on"]["workflow_dispatch"]
    inputs = dispatch["inputs"]
    assert inputs["publish"]["default"] == "false"
    assert "expected_sha256" in inputs

    job = workflow["jobs"]["release"]
    assert "github.ref == 'refs/heads/main'" in job["if"]
    steps = job["steps"]
    metadata = next(step for step in steps if step.get("name") == "Genera metadati")
    artifact = next(step for step in steps if step.get("name") == "Conserva APK firmato per verifica sul dispositivo")
    release = next(step for step in steps if step.get("name") == "Pubblica release")

    assert "EXPECTED_SHA256" in metadata["env"]
    assert "Per pubblicare indicare" in metadata["run"]
    assert "non coincide" in metadata["run"]
    assert artifact["uses"] == "actions/upload-artifact@v4"
    assert "dist/nextdo-viaggi.apk" in artifact["with"]["path"]
    assert steps.index(artifact) < steps.index(release)
    assert "github.event_name == 'push' || inputs.publish" in release["if"]
