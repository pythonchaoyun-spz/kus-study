# Decision Record: pstack 凍結

- 日期: 2027-01-01
- 決定者: Ku

## 背景

pstack 多 agent 流水線的前提是 agent 間能自動喚醒交接。
實測結論: 各 agent 喚醒機制互不相通（Cue/GitHub 事件、Ginny 靠 GM、Meta AI 讀不到 PR comment），無共同事件通道。
結果人類變成人肉匯流排，手動貼上成本抵銷流程價值。

## 決定

- pstack 凍結，不再擴建，不視為未完成工程
- 保留: verify-kus-study skill、證據綁 head SHA 紀律、feature card 知識庫（單 agent 亦可用）
- 砍除: 派工包格式、簽名、狀態標籤等交接儀式
- 日常採輕量檔: Producer branch + 測試證據 + 人類 merge

## 重啟條件

出現經實測能跨 agent 喚醒的共同機制，且一輪人類手動貼上不超過三次，才重新評估。

## 教訓

推流程前先驗證關鍵前提（喚醒可行性），不先蓋 skill 和協議再發現地基不存在。
