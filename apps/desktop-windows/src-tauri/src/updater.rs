use serde::{Deserialize, Serialize};
use tauri::AppHandle;

const MANIFEST_URL: &str =
    "https://github.com/kimver2/cal-widget/releases/download/latest/version.json";
const ALLOWED_URL_PREFIX: &str = "https://github.com/kimver2/cal-widget/releases/download/";

#[derive(Debug, Deserialize)]
struct RemoteVersionManifest {
    build: u32,
    version: String,
    #[serde(default)]
    notes: String,
    windows_url: String,
    #[serde(default)]
    windows_sha256: Option<String>,
}

#[derive(Debug, Serialize, Clone)]
pub struct UpdateCheckResult {
    pub current_build: u32,
    pub current_version: String,
    pub latest_build: u32,
    pub latest_version: String,
    pub notes: String,
    pub download_url: String,
    pub sha256: Option<String>,
    pub update_available: bool,
}

pub fn current_build_number() -> u32 {
    option_env!("CALWIDGET_BUILD_NUMBER")
        .and_then(|s| s.parse::<u32>().ok())
        .unwrap_or(0)
}

pub fn current_version_string() -> String {
    let b = current_build_number();
    if b > 0 {
        format!("0.1.{}", b)
    } else {
        "0.1.0-dev".to_string()
    }
}

#[cfg(target_os = "windows")]
mod imp {
    use super::*;
    use std::os::windows::process::CommandExt;
    use std::path::PathBuf;
    use std::process::Command;
    use tauri::Manager;

    const CREATE_NO_WINDOW: u32 = 0x0800_0000;

    fn resolve_staging_path(app: &AppHandle, current_exe: &PathBuf) -> PathBuf {
        let alongside = current_exe.with_extension("exe.new");
        if let Some(parent) = alongside.parent() {
            let probe = parent.join(".calwidget_write_test");
            if std::fs::write(&probe, b"ok").is_ok() {
                let _ = std::fs::remove_file(&probe);
                return alongside;
            }
        }
        if let Ok(dir) = app.path().app_local_data_dir() {
            let _ = std::fs::create_dir_all(&dir);
            return dir.join("CalWidget.exe.new");
        }
        alongside
    }

    pub fn cleanup_pending_update_file(app: &AppHandle) {
        if let Ok(current_exe) = std::env::current_exe() {
            let alongside = current_exe.with_extension("exe.new");
            let _ = std::fs::remove_file(alongside);
        }
        if let Ok(dir) = app.path().app_local_data_dir() {
            let _ = std::fs::remove_file(dir.join("CalWidget.exe.new"));
        }
    }

    pub fn check_for_update() -> Result<UpdateCheckResult, String> {
        let ps_cmd = r#"
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$wc = New-Object System.Net.WebClient
$wc.Encoding = [System.Text.Encoding]::UTF8
$wc.Headers.Add('User-Agent', 'CalWidget-Updater')
$wc.DownloadString($env:CALWIDGET_MANIFEST_URL)
"#;

        let output = Command::new("powershell.exe")
            .args([
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-Command",
                ps_cmd,
            ])
            .env("CALWIDGET_MANIFEST_URL", MANIFEST_URL)
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .map_err(|e| format!("업데이트 확인 실행 실패: {}", e))?;

        if !output.status.success() {
            let err_text = String::from_utf8_lossy(&output.stderr);
            let brief: String = err_text.trim().chars().take(160).collect();
            return Err(if brief.is_empty() {
                "업데이트 서버에 연결하지 못했습니다.".to_string()
            } else {
                format!("업데이트 서버 연결 실패: {}", brief)
            });
        }

        let raw_body = String::from_utf8(output.stdout)
            .map_err(|e| format!("업데이트 응답 디코딩 실패: {}", e))?;
        let clean_body = raw_body.trim().trim_start_matches('\u{feff}');
        let manifest: RemoteVersionManifest = serde_json::from_str(clean_body)
            .map_err(|e| format!("업데이트 정보 파싱 실패: {}", e))?;

        if !manifest.windows_url.starts_with(ALLOWED_URL_PREFIX) {
            return Err("허용되지 않은 업데이트 다운로드 URL입니다.".to_string());
        }

        let current_build = current_build_number();
        let update_available = current_build > 0 && manifest.build > current_build;

        Ok(UpdateCheckResult {
            current_build,
            current_version: current_version_string(),
            latest_build: manifest.build,
            latest_version: manifest.version,
            notes: manifest.notes,
            download_url: manifest.windows_url,
            sha256: manifest.windows_sha256,
            update_available,
        })
    }

    pub fn download_and_apply_update(
        app: &AppHandle,
        download_url: String,
        expected_sha256: Option<String>,
    ) -> Result<(), String> {
        if !download_url.starts_with(ALLOWED_URL_PREFIX) {
            return Err("허용되지 않은 업데이트 URL입니다.".to_string());
        }

        let current_exe = std::env::current_exe()
            .map_err(|e| format!("현재 실행 파일 경로 확인 실패: {}", e))?;
        let new_exe = resolve_staging_path(app, &current_exe);
        let _ = std::fs::remove_file(&new_exe);

        // 환경변수로 URL/경로/해시를 전달해 PowerShell 문자열 인젝션을 방지합니다.
        let dl_script = r#"
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$url = $env:CALWIDGET_DL_URL
$dst = $env:CALWIDGET_DL_DST
$expectedSha = $env:CALWIDGET_DL_SHA
$wc = New-Object System.Net.WebClient
$wc.Headers.Add('User-Agent', 'CalWidget-Updater')
$wc.DownloadFile($url, $dst)
Unblock-File -LiteralPath $dst -ErrorAction SilentlyContinue
$item = Get-Item -LiteralPath $dst
if ($item.Length -lt 1048576) {
  Remove-Item -LiteralPath $dst -Force -ErrorAction SilentlyContinue
  throw 'Downloaded file is too small.'
}
if ($expectedSha -and $expectedSha.Trim().Length -gt 0) {
  $actualSha = (Get-FileHash -LiteralPath $dst -Algorithm SHA256).Hash.ToLowerInvariant()
  if ($actualSha -ne $expectedSha.Trim().ToLowerInvariant()) {
    Remove-Item -LiteralPath $dst -Force -ErrorAction SilentlyContinue
    throw 'SHA256 verification failed.'
  }
}
"#;

        let dl_output = Command::new("powershell.exe")
            .args([
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-Command",
                dl_script,
            ])
            .env("CALWIDGET_DL_URL", &download_url)
            .env("CALWIDGET_DL_DST", new_exe.to_string_lossy().as_ref())
            .env(
                "CALWIDGET_DL_SHA",
                expected_sha256.as_deref().unwrap_or(""),
            )
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .map_err(|e| format!("업데이트 다운로드 실행 실패: {}", e))?;

        if !dl_output.status.success() {
            let _ = std::fs::remove_file(&new_exe);
            return Err("새 버전 다운로드 또는 무결성 검증에 실패했습니다.".to_string());
        }

        let swap_script_path = std::env::temp_dir().join("calwidget_self_update.ps1");
        let swap_script = r#"
param(
  [int]$PidToWait,
  [string]$NewFile,
  [string]$TargetFile
)
try {
  Wait-Process -Id $PidToWait -Timeout 20 -ErrorAction SilentlyContinue
} catch {}
Start-Sleep -Milliseconds 350
for ($i = 0; $i -lt 30; $i++) {
  try {
    Move-Item -LiteralPath $NewFile -Destination $TargetFile -Force
    break
  } catch {
    Start-Sleep -Milliseconds 500
  }
}
if (Test-Path -LiteralPath $TargetFile) {
  Start-Process -FilePath $TargetFile
}
Remove-Item -LiteralPath $MyInvocation.MyCommand.Path -Force -ErrorAction SilentlyContinue
"#;

        std::fs::write(&swap_script_path, swap_script)
            .map_err(|e| format!("업데이트 교체 스크립트 생성 실패: {}", e))?;

        let pid_str = std::process::id().to_string();
        Command::new("powershell.exe")
            .args([
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-WindowStyle",
                "Hidden",
                "-File",
                swap_script_path.to_string_lossy().as_ref(),
                "-PidToWait",
                &pid_str,
                "-NewFile",
                new_exe.to_string_lossy().as_ref(),
                "-TargetFile",
                current_exe.to_string_lossy().as_ref(),
            ])
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()
            .map_err(|e| format!("업데이트 적용 프로세스 실행 실패: {}", e))?;

        app.exit(0);
        Ok(())
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use super::*;

    pub fn cleanup_pending_update_file(_app: &AppHandle) {}

    pub fn check_for_update() -> Result<UpdateCheckResult, String> {
        Ok(UpdateCheckResult {
            current_build: current_build_number(),
            current_version: current_version_string(),
            latest_build: current_build_number(),
            latest_version: current_version_string(),
            notes: String::new(),
            download_url: String::new(),
            sha256: None,
            update_available: false,
        })
    }

    pub fn download_and_apply_update(
        _app: &AppHandle,
        _download_url: String,
        _expected_sha256: Option<String>,
    ) -> Result<(), String> {
        Err("자동 업데이트는 Windows 실행 환경에서만 지원됩니다.".to_string())
    }
}

pub use imp::{check_for_update, cleanup_pending_update_file, download_and_apply_update};
