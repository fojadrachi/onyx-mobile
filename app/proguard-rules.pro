# org.json und Play Services bringen eigene Regeln mit; hier ist nichts Zusätzliches nötig.

# Discord Social SDK: nativer Code ruft Java-Klassen und -Methoden über JNI auf
-keep class com.discord.** { *; }
-dontwarn com.discord.**
# Rückrufe aus discord_presence.cpp (onRefreshToken, onLinkFailed) und die native-Methoden
-keep class de.fojadrachi.onyx.discord.DiscordPresence { *; }
