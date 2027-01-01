Cert DN: CN=Ku Study, O=Ku, C=SG
Cert SHA-256: 5c895a3274a4d3699d196eff24365b8c452485ff0d522c2086de074c9ab729c3
build81: 阿酷書房-build81.apk, package com.example.einkreader, versionCode 81, versionName 1.81, APK SHA-256 3fb9271c02b86c26d89284f504565b074d60d5dcc20920e22526cde269c8058e
build82: 阿酷書房-build82.apk, versionCode 82, versionName 1.82, APK SHA-256 b46e4d3f7d9c8ffd05e5f18aaa342781ec3f1d76520c8f3c3127b4500b24d445
兩版 apksigner 實測指紋一致；家裡驗收獨立實測 PASS（檔名 Build Number、vc81→82、指紋一致、git 無 signing 檔）。
Keystore 在 repo 外、密碼不進聊天/repo；加密備份還原驗證通過；缺口：備份尚未離開 VM，off-VM NOT_DONE，不併入 PASS，後台搬移中。
狀態：staging，未進 ready，未通知刷機。首次切換需備份後卸一次，之後覆蓋升級。

---

## 覆蓋升級實測補證（KUS-OVERWRITE-TEST-2027-01-01-04）

- Task key: `KUS-OVERWRITE-TEST-2027-01-01-04`
- Date: `2027-01-01`
- Workflow run: https://github.com/pythonchaoyun-spz/kus-study/actions/runs/53119937186 （run ID `53119937186`, `completed` / `success`, head `0e00c8e1cd28b42190ab3d2a34e72b41825fbe91`, temporary branch `tmp/overwrite-test-2027-01-01-04` deleted after capture）
- Artifact: `overwrite-test-2027-01-01-04-evidence`（ID `18393747407`, `873,911` bytes zip, 44 files）
- Slack evidence: https://kuiscool.slack.com/archives/C0CU6GLT27Q/p1798796367530709
- Environment: GitHub Actions `ubuntu-latest`, Android emulator `api-level: 34` (`google_apis`, `x86_64`, `1860x2481` @ `300dpi`)
- Result: **4/4 PASS**
  1. `build81` 安裝＋種子資料：`adb install build81.apk` -> `Success`（`versionCode=81`, `versionName=1.81`, `firstInstallTime=2027-01-01 09:35:48`, `lastUpdateTime=2027-01-01 09:35:48`, `userId`/`appId=10192`）；透過 app 內 SAF `匯入 EPUB` 匯入 `overwrite-test-book.epub`（`2769` B，書名 `覆蓋測試書04`，標記字串 `OVERWRITE-SENTINEL-2027-01-01-04`）；落地檔案 `/data/data/com.example.einkreader/files/books/a506bc861cdf6432.epub`（SHA-256 `5c071247ea0128c5030ef708a33c84f5957af9636cde5961ee316b1d8398174f`）及 `eink_reader.preferences_pb`（SHA-256 `0f4d52a7b601cceda96d37032b15e79cad8f59a73354fb1095b31ffb78d5c157`）。
  2. `adb install -r build82.apk`：`Success`（原地覆蓋，未卸載）；`PackageManager` 日誌紀錄 `Retain data and using new`；`firstInstallTime` 未變（`2027-01-01 09:35:48`）、`userId`/`appId` 未變（`10192`）、`lastUpdateTime` 更新為 `2027-01-01 09:37:05`。
  3. 升級後驗證：`versionCode=82`, `versionName=1.82`；啟動前 EPUB 與 DataStore SHA-256 逐位元零差異；冷啟動 `am start -W` `Status: ok` / `977ms`、PID `5986` 穩定、crash logcat 為空（`0` bytes）、`FATAL EXCEPTION` / `ANR` 皆為 0；啟動後 EPUB SHA-256 不變，DataStore 保留原書記錄（`lo` 由 `0` 更新為 `1798796239773`）；截圖（`05-build81-shelf-with-book.png`, `10-build82-shelf-after.png`, `11-build82-book-reopened.png`）確認 `覆蓋測試書04` 與 `OVERWRITE-SENTINEL-2027-01-01-04`。
  4. APK SHA-256 與簽章一致：`build81.apk` `3fb9271c02b86c26d89284f504565b074d60d5dcc20920e22526cde269c8058e`、`build82.apk` `b46e4d3f7d9c8ffd05e5f18aaa342781ec3f1d76520c8f3c3127b4500b24d445`，兩版皆為 v2 簽章 `CN=Ku Study, O=Ku, C=SG`，cert SHA-256 `5c895a3274a4d3699d196eff24365b8c452485ff0d522c2086de074c9ab729c3`。

### 仍未關閉 / 未驗證事項
- `off-VM` 加密 keystore 備份仍為 `NOT_DONE`（未併入 PASS）。
- 本地簽章 cert（`CN=Ku Study, O=Ku, C=SG`, `5c895a3274a4d3699d196eff24365b8c452485ff0d522c2086de074c9ab729c3`）與 GitHub Actions `Build APK #24` continuity cert（`CN=kus-study, O=kus-study, C=SG`, `6aaa6d3b1d71896b58fe54dccf8b79a94a6814f79a2e7a3189c87ed9dfd07960`）不同；持舊簽章裝置首次切換須先備份後卸載一次。
- 未在實體 BOOX / 實機執行覆蓋升級測試。
- 狀態維持 `staging`（未進 `ready`，未通知刷機）。
- 較早的 workflow run `53119355940` 因 MediaStore/hint 匯入問題已被取代，不採計其結果。
