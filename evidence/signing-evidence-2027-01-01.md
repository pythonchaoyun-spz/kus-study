Cert DN: CN=Ku Study, O=Ku, C=SG
Cert SHA-256: 5c895a3274a4d3699d196eff24365b8c452485ff0d522c2086de074c9ab729c3
build81: 阿酷書房-build81.apk, package com.example.einkreader, versionCode 81, versionName 1.81, APK SHA-256 3fb9271c02b86c26d89284f504565b074d60d5dcc20920e22526cde269c8058e
build82: 阿酷書房-build82.apk, versionCode 82, versionName 1.82, APK SHA-256 b46e4d3f7d9c8ffd05e5f18aaa342781ec3f1d76520c8f3c3127b4500b24d445
兩版 apksigner 實測指紋一致；家裡驗收獨立實測 PASS（檔名 Build Number、vc81→82、指紋一致、git 無 signing 檔）。
Keystore 在 repo 外、密碼不進聊天/repo；加密備份還原驗證通過；缺口：備份尚未離開 VM，off-VM NOT_DONE，不併入 PASS，後台搬移中。
狀態：staging，未進 ready，未通知刷機。首次切換需備份後卸一次，之後覆蓋升級。
