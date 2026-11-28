# QuickShop-Reremake

[![Codacy Badge](https://app.codacy.com/project/badge/Grade/e33e2fafe3ac4d4eb9048d154bbd874e)](https://www.codacy.com/gh/PotatoCraft-Studio/QuickShop-Reremake/dashboard?utm_source=github.com&amp;utm_medium=referral&amp;utm_content=PotatoCraft-Studio/QuickShop-Reremake&amp;utm_campaign=Badge_Grade)
[![CodeFactor](https://www.codefactor.io/repository/github/potatocraft-studio/quickshop-reremake/badge)](https://www.codefactor.io/repository/github/potatocraft-studio/quickshop-reremake)
![BuildStatus](https://ci.codemc.io/job/PotatoCraft-Studio/job/QuickShop-Reremake/21/badge/icon)
![TestsPassed](https://img.shields.io/jenkins/tests?compact_message&jobUrl=https://ci.codemc.io/job/PotatoCraft-Studio/job/QuickShop-Reremake)
![Contributors](https://img.shields.io/github/contributors/potatocraft-studio/QuickShop-Reremake)
[![FOSSA Status](https://app.fossa.com/api/projects/git%2Bgithub.com%2FPotatoCraft-Studio%2FQuickShop-Reremake.svg?type=shield)](https://app.fossa.com/projects/git%2Bgithub.com%2FPotatoCraft-Studio%2FQuickShop-Reremake?ref=badge_shield)
---

![Java](https://img.shields.io/badge/java-version%208%2B%20(currently%20is%208--16)-orange)
![MC](https://img.shields.io/badge/minecraft-java%20edition%201.15%2B-blueviolet)
![Ver](https://img.shields.io/spiget/version/62575?label=version)
![Downloads](https://img.shields.io/spiget/downloads/62575?label=downloads)
![Rating](https://img.shields.io/spiget/rating/62575?label=rating)
---

QuickShop is a **FREE** shop plugin that allows players to easily sell/buy any items from a chest without any commands. In fact,
none of the commands that QuickShop provides are ever needed by a player. QuickShop-Reremake is a **FREE** fork of QuickShop
NotLikeMe with more features, bug fixes and other improvements.  
QuickShop-Reremake is made by PotatoCraft Studio
from [KaiKikuchi's QuickShop upstream repository](https://github.com/KaiKikuchi/QuickShop).

This repository is a further fork of QuickShop-Reremake, focusing on Kotlin migration, native Folia support, modern Paper APIs, PacketEvents, and NegiLib integration.

本リポジトリは QuickShop-Reremake をさらにフォークした派生プロジェクトである。Kotlin への移行、Folia へのネイティブ対応、Paper 公式 API への移行、PacketEvents および NegiLib との統合を主な目的とする。

## Support

| <a href="https://discord.gg/bfefw2E"/> <img src="/.github/icons/Discord.svg" width="100" height="100" />| <a href="https://github.com/PotatoCraft-Studio/QuickShop-Reremake/issues"><img src="/.github/icons/Github.png" width="100" height="100" />|
| :---: | :---: |
| [**Discord**](https://discord.gg/bfefw2E) | [**Github Issues**](https://github.com/PotatoCraft-Studio/QuickShop-Reremake/issues) |

## Features

- Easy to use
- Toggleable Display Item on top of the chest
- NBT Data, Enchantment, Tool Damage, Potion, and Mob Egg support
- Unlimited chest support
- Blacklist support & bypass permissions
- Shops that buy and sell items at the same time (Using double chests)
- Customisable permission checks
- UUID support
- Better shop protection [Reremake]
- Item display name i18n [Reremake]
- Enchantment display name i18n [Reremake]
- A cool item preview [Reremake]
- World/region protection plugins support [Reremake]
- PacketEvents based virtual item displays on this fork
- Powerful API [Reremake]
- Optimized performance [Reremake]

## Downloads

The links below are for the upstream project. This fork’s downloads will appear in its GitHub Releases. [Fork releases](https://github.com/mituba4154/QuickShop-Reremake/releases)

| <a href="https://www.spigotmc.org/resources/62575/"><img src="/.github/icons/Spigot.png" width="100" height="90" /></a> | <a href="https://dev.bukkit.org/projects/quickshop-reremake"><img src="/.github/icons/Bukkit.png" width="100" height="100" /></a></a> | <a href="https://www.mcbbs.net/thread-1426607-1-1.html"><img src="/.github/icons/MCBBS.png" width="100" height="100" /></a> | <a href="https://ci.codemc.io/job/PotatoCraft-Studio/job/QuickShop-Reremake-SNAPSHOT/"><img src="/.github/icons/Jenkins.svg" width="85" height="100" /></a>
 | :---: | :---: | :---: | :---: |
| **Spigot** | **BukkitDev** | **MCBBS** | **Jenkins** |

## Contribute

Work for this fork belongs in [mituba4154/QuickShop-Reremake](https://github.com/mituba4154/QuickShop-Reremake). See [AGENTS.md](AGENTS.md) for the push and pull request rules.

To compile this fork and debug it by yourself, please follow these steps (the upstream `-Pdebug` profile and signature check no longer exist in this fork):

0. Make sure you're using JDK 25 in your PATH. The output targets Java 17 bytecode.
1. Compile the project: `mvn -DskipTests clean package`. The plugin is `target/QuickShop.jar`.
2. Start a Paper or Folia server with NegiLib installed. No extra JVM flag is needed.

## Maven

The coordinates below are for the upstream project. Build this fork using the Maven command under [Fork development](#fork-development--このフォークの開発状況).

```XML

<repository>
    <id>quickshop-repo</id>
    <url>https://repo.codemc.io/repository/maven-public/</url>
</repository>

<dependency>
<groupId>org.maxgamer</groupId>
<artifactId>QuickShop</artifactId>
<version>{VERSION}</version>
<scope>provided</scope>
</dependency>
```

## Bstats

[![BigImage](https://bstats.org/signatures/bukkit/QuickShop-Reremake.svg)](https://bstats.org/plugin/bukkit/QuickShop-Reremake/3320)

## Fork development / このフォークの開発状況

**English.** The badges above describe the original project. This fork targets Minecraft 1.20–26.3 and builds with Maven and JDK 25. The plugin targets Java 17 bytecode. Startup was verified on Paper 1.20.6 and 26.3 with Java 25. Folia 26.3 has passed an isolated startup check with a temporary Folia manifest. Production Folia support and the rest of the version range still need verification.

- Build with `mvn -Dmaven.test.skip=true clean package`. The plugin is `target/QuickShop.jar`.
- Place the JAR in the server's `plugins/` directory. The default economy configuration uses Vault and a Vault-compatible economy provider.
- Install NegiLib Runtime with support for the public NegiLib API 1.22 and its inventory renderer. It is required at startup and provides the inventory UI for Java and Bedrock clients. Install PacketEvents to enable virtual item displays. Client-side operation and the supported version range of the required Runtime still need verification.
- The Java-to-Kotlin migration is in progress. QuickShop uses public Paper and Adventure APIs for sign text and item hover text. The build no longer needs helper or NBTAPI.
- Keep a copy of the existing QuickShop data directory before upgrading. The database and item formats are retained, with migration verification pending.
- The original authors and contributors retain their attribution. See the [GPL license](LICENSE) and [upstream project](https://github.com/PotatoCraft-Studio/QuickShop-Reremake).

**日本語。** 冒頭のバッジは上流プロジェクトの情報を示す。このフォークの対応目標は Minecraft 1.20〜26.3 で、ビルドには JDK 25 を使い、プラグインの出力は Java 17 向けとする。Paper 1.20.6 と 26.3 は Java 25 で起動を確認した。Folia 26.3 では検証用の記述子を使って起動を確認した段階であり、正式対応とほかのバージョンの検証が残っている。

- Maven で `mvn -Dmaven.test.skip=true clean package` を実行する。生成物は `target/QuickShop.jar`。
- JAR をサーバーの `plugins/` に置く。既定の経済設定では Vault と対応する経済プラグインを使う。
- 起動には、公開 NegiLib API 1.22 とインベントリ描画に対応する NegiLib Runtime が必要。Java Edition と Bedrock Edition の両方でインベントリ UI を使う。仮想アイテム表示には PacketEvents を導入する。実クライアントでの操作と、必須 Runtime が対応するバージョンの範囲は未検証。
- Kotlin への移行は進行中。看板とアイテムのホバー表示には Paper・Adventure の公開 API を使う。helper と NBTAPI への依存は廃止した。
- 既存環境から更新する場合、QuickShop のデータディレクトリを退避してから JAR を差し替える。保存形式は維持している。旧データを使った移行確認は未実施。
- 上流開発者と貢献者への帰属を維持し、GPL の条件を継承する。 [ライセンス](LICENSE) [フォーク元](https://github.com/PotatoCraft-Studio/QuickShop-Reremake)

## License

[![FOSSA Status](https://app.fossa.com/api/projects/git%2Bgithub.com%2FPotatoCraft-Studio%2FQuickShop-Reremake.svg?type=large)](https://app.fossa.com/projects/git%2Bgithub.com%2FPotatoCraft-Studio%2FQuickShop-Reremake?ref=badge_large)

## Developer API

```java
Plugin plugin = Bukkit.getPluginManager().getPlugin("QuickShop");
if(plugin != null){
    QuickShopAPI api = (QuickShopAPI)plugin;
    api.xxxx;
}
```
