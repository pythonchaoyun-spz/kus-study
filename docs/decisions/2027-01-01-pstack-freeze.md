# Decision Record: 跨平台 pstack 凍結（以 Meta AI / Ginny 作為必經節點）

- 日期: 2027-01-01（同日修訂：縮窄凍結範圍）
- 決定者: Ku

## 背景

跨平台 pstack 多 agent 流水線的前提是跨平台 agent 間能自動喚醒交接。
實測結論: 各平台 agent 喚醒機制互不相通（Cue/GitHub 事件、Ginny 靠 GM、Meta AI 讀不到 PR comment），無共同事件通道。
結果人類變成人肉匯流排，手動貼上成本抵銷流程價值。

## 決定

- 跨平台 pstack（以 Meta AI / Ginny 作為必經節點）凍結，不再擴建，不視為未完成工程
- Cue 內 pipeline 不凍結：阿管、阿碼、Verifier 同平台交接照常運作，Verifier 取證已實測 OK
- 保留: `verify-kus-study` skill、證據綁 exact `head SHA` 紀律、feature card 知識庫、`feature branch + PR`、Ku（人類）merge
- 強制簽名與派工格式維持取消／改為可選（連同狀態標籤等交接儀式不恢復強制）；Cue 內交接需要時可自行使用

## 重啟條件

僅針對跨平台 pstack：出現經實測能跨平台喚醒的共同機制，且一輪人類手動貼上不超過三次，才重新評估。

## 教訓

推流程前先驗證關鍵前提（喚醒可行性），不先蓋 skill 和協議再發現地基不存在。
