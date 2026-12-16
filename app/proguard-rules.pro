# 使っているライブラリ(OkHttp・WorkManager・kotlinx.serialization)は、必要な設定を自分で持っている。
# Store.kt の @Serializable も kotlinx.serialization の設定で守られる。
# 落ちたときの行番号が分かるように残す
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
