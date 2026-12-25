# FileProvider 由 manifest 參照，R8 預設會保留；這裡明確保留以防萬一。
-keep class androidx.core.content.FileProvider { *; }
