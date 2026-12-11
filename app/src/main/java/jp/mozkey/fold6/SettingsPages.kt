package jp.mozkey.fold6

/** The settings home lists these pages; each one groups the rows a person looks for together. */
internal enum class SettingsPage(val title: String, val summary: String) {
    APPEARANCE("見た目", "配色・キーの高さ・変換候補の行数と文字サイズ・フリック文字の表示"),
    KEYS("キーの配置", "改行や削除などの操作キー・片手モードのボタン・画面下端の余白"),
    COVER("閉じたとき（カバー画面）", "キーボードの位置・片手モードの幅・日本語と英字の配列"),
    MAIN("開いたとき（メイン画面）", "分割キーボード・左右の配列・位置と大きさ"),
    TYPING("入力と操作", "フリックの距離・長押し・フリック割り当て・振動と音"),
    CONVERSION("変換と学習", "ライブ変換・AI による変換・シークレットモード・履歴"),
    ABOUT("辞書とアプリ情報", "ユーザー辞書・同梱データと診断情報・ライセンス"),
}
