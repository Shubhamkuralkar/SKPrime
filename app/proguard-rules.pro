# Room, WorkManager and Compose ship their own consumer rules.
# Workers are instantiated reflectively by WorkManager's default factory.
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
