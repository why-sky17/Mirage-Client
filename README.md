<p align="center">
  <img src="Mirage-Client.png" width="460" alt="Mirage Client">
</p>

<h1 align="center">Mirage Client</h1>
<p align="center"><strong>0.9.3 beta</strong> · Fabric · Minecraft Java Edition</p>

[**Download Mirage 0.9.3 beta**](https://github.com/why-sky17/Mirage-Client/releases/tag/v0.9.3-beta)

Mirage is a Fabric mod for Minecraft Java Edition. I built it for practice worlds and recording videos. You can set up a fight, film it with Freecam, or use a world seed to find a spot for your next shot.

## Getting started

1. Check your Minecraft version in the launcher. Download **one Mirage jar** from the release assets. For Minecraft 26.3, pick `mirage-0.9.3-beta+mc26.3.jar`.
2. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.19.5. Put Mirage and [Fabric API](https://modrinth.com/mod/fabric-api) in your instance's `mods` folder.
3. Launch Minecraft with Fabric and join a world. Press **Right Shift** to open Mirage or **F8** to turn off all modules. You can change both keys in Minecraft's Controls menu.

Each jar targets one exact Minecraft version. The 26.1 build only works on 26.1.

| Minecraft | Java | Fabric API used for testing |
| --- | --- | --- |
| 1.21.11 | 21 | 0.141.4+1.21.11 |
| 26.1 | 25 | 0.145.1+26.1 |
| 26.2 | 25 | 0.161.0+26.2 |
| 26.3 | 25 | 0.169.0+26.3 |

## New in 0.9.3

TradingBot, HPPot and BuffPot are now in **Player**. You can also pick a theme color with a live preview or paste a hex code.

- **TradingBot** watches for trades that match your enchantment, level and price. Save a list of targets, roll automatically or check trades yourself. The default price cap is 21 emeralds. Auto mode stops before your axe breaks.
- **HPPot** puts healing potions in your chosen slots and restores your gear after you throw them. Set a health limit to avoid wasting a bind.
- **BuffPot** lets you choose effects, potion variants and throw speed. You can skip effects you already have.
- **InstaCart and AutoXbow** get cart restocking, optional Blast Protection swaps and a damage check. We also adjusted timing for higher ping.
- **HitWeb** skips wet targets. **AutoAnchor** recognizes offhand totems. **SAFE** now disables TriggerBot.

**A note on Grim**

We fixed several input and camera bugs behind reports of repeated flags. Some alerts still need testing, including MultiActionsC, RotationPlace and PacketOrderB. We reproduced bursts of Simulation and an AntiKB alert on vanilla during water tests. Those look like false positives in that scenario. Other alerts may have different causes.

## Inside the menu

- **Combat** has AimAssist, ShieldBreaker, BreachSwap, WTap, and AutoTotem.
- **Render** has Freecam, Chams, FullBright, and TRIAL for tracking spawners and vaults.
- **World** is where you enter your seed. SeedRay and Structures use it to predict where ores and structures generated. If someone already mined an ore, the prediction can still point to an empty spot.
- **Misc** lets you change the theme, customize hit and kill effects, and mark where players logged out.
- **Player** includes AutoEat, AutoLog, AutoReconnect, TradingBot, HPPot and BuffPot.

Only use Mirage on servers where you have permission. Some modules automate actions or show information that server rules may prohibit. Mirage blocks connections to certain servers. Safe Mode doesn't guarantee that a server allows the remaining features.

## Found a bug?

[Open an issue](https://github.com/why-sky17/Mirage-Client/issues/new) with your Minecraft version, other mods, and the steps that led to the problem. If you include logs, remove personal details first.

To build your own copy, see [Building Mirage](BUILDING.md).

## License

Mirage Client is released under the [MIT License](LICENSE).
