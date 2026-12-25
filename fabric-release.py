"""Build exact-version Fabric betas from the Mirage source and shared scanners on Windows."""

from pathlib import Path
from hashlib import sha256
from functools import cache as memoize
import os, json, sys, subprocess as sp, zipfile, urllib.request as url, shutil, re

root = Path(__file__).resolve().parent
os.chdir(root)
version = "0.9.3-beta"
meta = Path(os.environ["APPDATA"]) / "ModrinthApp/meta"
jdk = Path(os.environ["JAVA_HOME"]) / "bin"
cache = Path.home() / ".gradle/caches/modules-2/files-2.1"


def splice(s, a, b, new):
    i = s.index(a)
    return s[:i] + new + s[s.index(b, i) :]


def adapt(s, name, v):
    for a, b in {
        "InputConstants.Type.KEYBOARD": "InputConstants.Type.KEYSYM",
        "InputConstants.isKeyDown(": "InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), ",
        "var animation = p.getMainHandItem().getAttackAnimation();": "",
        "MAIN_HAND, animation, false": "MAIN_HAND",
        "var animation = player.getOffhandItem().getAttackAnimation();": "",
        "OFF_HAND, animation, false": "OFF_HAND",
        "import org.lwjgl.sdl.SDLMouse;": "",
        "SDLMouse.SDL_WarpMouseInWindow": "org.lwjgl.glfw.GLFW.glfwSetCursorPos",
        "resyncMousePosition()": "setIgnoreFirstMove()",
        "@Override public VertexConsumer setUv3": "public VertexConsumer setUv3",
        "vanilla.fullResources()": "vanilla",
        "RegistryDataLoader.WORLD_REGISTRIES": "RegistryDataLoader.WORLDGEN_REGISTRIES",
        "import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;": "",
        "loaded.lookupOrThrow(Registries.NOISE), seed, settings.value()": "loaded, nether ? NoiseGeneratorSettings.NETHER : NoiseGeneratorSettings.OVERWORLD, seed",
        "rs.createClimateSampler(SamplerContext.EMPTY_UNCACHED)": "rs.sampler()",
        "fork, world.randomState())": "fork, world.climateSampler())",
        "world.seed(), ChunkPos.ZERO, world.biomeSource()": "world.seed(), world.biomeSource()",
        "world.climateSampler(),\n\t\t\t\t\tworld.randomState(),": "world.randomState(),",
        "generator.getBiomeSource().createResolver(sampler)": "generator.getBiomeSource()",
        "resolver.getNoiseBiome(x, y, z)": "resolver.getNoiseBiome(x, y, z, sampler)",
    }.items():
        s = s.replace(a, b)
    if v != "26.2":
        for a, b in {
            ".gui.screen()": ".screen",
            ".gui.setScreen(": ".setScreen(",
            ".gui.hud.isHidden()": ".options.hideGui",
            ".gui.hud.setOverlayMessage": ".gui.setOverlayMessage",
            ".gameRenderer.mainCamera()": ".gameRenderer.getMainCamera()",
            ".collectPerFrameRenderThreadGizmos()": ".collectPerFrameGizmos()",
            "Items.COPPER_BLOCK.weathering().unaffected()": "Items.COPPER_BLOCK",
        }.items():
            s = s.replace(a, b)
    if name == "ClickGuiScreen.java":
        s = splice(
            s,
            "int buttons = org.lwjgl.sdl.",
            "\n\t}",
            "return org.lwjgl.glfw.GLFW.glfwGetMouseButton(minecraft.getWindow().handle(), menuSecondary) == 1;",
        )
        s = splice(
            s,
            "InputConstants.grabMouse(",
            "\n\t}",
            """InputConstants.grabOrReleaseMouse(minecraft.getWindow(), InputConstants.CURSOR_DISABLED, freezeX, freezeY);
        lastLookX = freezeX;
        lastLookY = freezeY;""",
        )
        s = s.replace(
            "private boolean freelook;", "private boolean freelook; private double lastLookX, lastLookY;"
        )
        s = s.replace(
            "InputConstants.releaseMouse(this.minecraft.getWindow(),",
            "InputConstants.grabOrReleaseMouse(minecraft.getWindow(), InputConstants.CURSOR_NORMAL,",
        )
        s = splice(
            s,
            "try (org.lwjgl.system.MemoryStack stack",
            "if (rx != 0",
            """{
            double x = minecraft.mouseHandler.xpos(), y = minecraft.mouseHandler.ypos();
            double rx = x - lastLookX, ry = y - lastLookY;
            lastLookX = x; lastLookY = y;
            """,
        )
    if name == "SeedOres.java":
        old = (root / "compat/SeedOres-26.2.java.in").read_text(encoding="utf-8")
        s = splice(s, "private static final Method CREATE_NOISE_CHUNK", "/** How many chunks", "")
        s = splice(
            s,
            "// 26.3's fillBiomesFromNoise",
            "terrain.put(pos.pack(), proto);",
            """proto.fillBiomesFromNoise(gen.getBiomeSource(), rs.sampler());
        proto.setPersistedStatus(ChunkStatus.BIOMES);
        level.put(proto);
        gen.fillFromNoise(Blender.empty(), rs, structures, proto).join();
        proto.setPersistedStatus(ChunkStatus.NOISE);
        gen.buildSurface(proto, new WorldGenerationContext(gen, world.heights()), rs, structures,
                level.getBiomeManager(), Blender.empty(), possible);
        carve(proto);
        proto.setPersistedStatus(ChunkStatus.CARVERS);
        """,
        )
        s = re.sub(
            r"^\s*(import .*?(?:AbstractOreFeature|MaterialRule|FeaturePlacer);|private MaterialRule materialRule;|materialRule = .*;|FeaturePlacer placer = .*;)$",
            "",
            s,
            flags=re.M,
        )
        s = s.replace(
            "placer.placeWithBiomeCheck(feature,", "feature.placeWithBiomeCheck(level, world.generator(),"
        ).replace("placer.place(feature,", "feature.place(level, world.generator(),")
        s = (
            s[: s.index("private static boolean placesOre")]
            + old[old.index("private void carve") : old.index("\n\t}", old.index("private void carve")) + 3]
            + "\n"
            + old[old.index("private static boolean placesOre") :]
        )
        extra = [
            line for line in old.splitlines() if line.startswith("import net.minecraft.") and line not in s
        ]
        s = s.replace("import ", chr(10).join(extra) + "\nimport ", 1)
    if v != "26.2":
        s = s.replace(
            "level.getBiomeManager(), Blender.empty(), possible",
            "level.getBiomeManager(), biomeRegistry, Blender.empty()",
        )
    return s


def older_renderer(s, name, v):
    if v == "26.3":
        return s
    if name == "CameraMixin.java":
        hook = (root / "compat/camera.java.in").read_text()
        params = ""
        if v == "1.21.11":
            params = "net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity entity, boolean detached, boolean mirror, "
        hook = hook.replace("@METHOD@", "setup" if v == "1.21.11" else "alignWithEntity")
        s = s[:s.rindex("}")] + hook.replace("@PARAMS@", params) + "}\n"
    if name == "Combat.java":
        hook = (root / "compat/view.java.in").read_text()
        i = s.index("private static UUID tracking;")
        s = s[:i] + hook + s[i:]
        i = s.index("\n", s.index("if (pitchPull != 0) p.setXRot"))
        s = s[:i] + """
        viewTick = p.tickCount;
        viewPlayer = p.getUUID();
        viewYaw = p.getYRot() - curYaw;
        viewPitch = p.getXRot() - curPitch;""" + s[i:]
    if name == "LightmapBrightnessMixin.java":
        s = s.replace("com.mojang.renderpearl.api.textures", "com.mojang.blaze3d.textures")
        if v != "26.2":
            s = s.replace("new org.joml.Vector4f(1.0F)", "0xffffffff")
        if v == "1.21.11":
            s = s.replace('method = "render"', 'method = "updateLightTexture"')
    if name == "MixinCheck.java":
        i = s.index('check(cl, "net.minecraft.client.Camera", "update"')
        s = s[:i] + 'check(cl, "net.minecraft.client.Camera", "alignWithEntity", "mirage$interpolateView");\n' + s[i:]
        if v == "1.21.11":
            s = s.replace('"alignWithEntity"', '"setup"')
            s = s.replace('"render", "mirage$fullbright"', '"updateLightTexture", "mirage$fullbright"')
    legacy = v != "26.2"
    if name == "Chams.java":
        if legacy:
            s = s.replace("delta.getGameTimeDeltaPartialTick(true),null,false", "delta.getGameTimeDeltaPartialTick(true),null")
            s = s.replace("nodes.submitMovingBlock(pose,block,EntityRenderState.NO_OUTLINE)", "nodes.submitMovingBlock(pose,block)")
        if v == "1.21.11":
            s = s.replace("block.cardinalLighting=mc.level.cardinalLighting();", "block.level=mc.level;").replace("block.lightEngine=mc.level.getLightEngine();","")
        s = s.replace(
            "import com.mojang.renderpearl.api.GpuFormat;",
            "" if legacy else "import com.mojang.blaze3d.GpuFormat;",
        )
        s = s.replace("null, GpuFormat.D32_FLOAT", "true" if legacy else "true, GpuFormat.RGBA8_UNORM")
        s = s.replace("nodes.setUseImprovedTransparency(false);", "")
        if legacy:
            s = s.replace(
                "GameRenderer game,", "SubmitNodeStorage nodes, FeatureRenderDispatcher features,"
            ).replace("game.mainRenderTarget()", "Minecraft.getInstance().getMainRenderTarget()")
            s = splice(s, "// The world frame", "var pose =", "")
        s = splice(
            s,
            "try (var frame",
            "\n\t}\n\n\tpublic void close",
            """var previous = RenderSystem.outputDepthTextureOverride;
            var color = RenderSystem.outputColorTextureOverride;
            // Keep every layer on the same pair of attachments until the complete model is ready.
            try {
                RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
                        depth.getColorTexture(), TRANSPARENT, depth.getDepthTexture(), CLEAR);
                RenderSystem.outputColorTextureOverride = depth.getColorTextureView();
                RenderSystem.outputDepthTextureOverride = depth.getDepthTextureView();
                DRAW
            } finally {
                RenderSystem.outputDepthTextureOverride = previous;
                RenderSystem.outputColorTextureOverride = color;
            }
            depth.blitAndBlendToTexture(target.getColorTextureView() DEST_DEPTH);"""
            # Vector4f() defaults to w=1 and blacks out the scene outside the model.
            .replace("TRANSPARENT", "0" if legacy else "new org.joml.Vector4f(0.0F)")
            .replace("DEST_DEPTH", "" if legacy else ", target.getDepthTextureView()")
            .replace("CLEAR", "1.0" if legacy else "0.0").replace(
                "DRAW",
                (
                    # Legacy renderers queue vertices. Flush while our depth view is still active.
                    "features.renderAllFeatures(); Minecraft.getInstance().renderBuffers().bufferSource().endBatch();"
                    if legacy
                    else "game.featureRenderDispatcher().renderAllFeatures(nodes);"
                ),
            )
            + ("" if legacy else "\n        } finally { view.popMatrix(); }"),
        )
    if legacy:
        s = s.replace("renderer.extract.LevelExtractor", "renderer.LevelRenderer").replace(
            "@Mixin(LevelExtractor.class)", "@Mixin(LevelRenderer.class)"
        )
        if name == "LevelRendererMixin.java":
            s = s.replace(
                "private GameRenderer gameRenderer;",
                """private net.minecraft.client.renderer.SubmitNodeStorage submitNodeStorage;
    @Shadow @Final private net.minecraft.client.renderer.feature.FeatureRenderDispatcher featureRenderDispatcher;""",
            )
            s = splice(
                s,
                '@Inject(method = "render"',
                "private void mirage$drawChams",
                """@Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;"))
    """,
            ).replace("draw(gameRenderer,", "draw(submitNodeStorage, featureRenderDispatcher,")
        s = s.replace('"render", "mirage$drawChams"', '"renderLevel", "mirage$drawChams"')
    if v == "1.21.11":
        for a, b in {
            "renderer.state.level.": "renderer.state.",
            '"extractRenderState", "mirage$tradeBanner"': '"render", "mirage$tradeBanner"',
            'method="extractRenderState"': 'method="render"',
            "GuiGraphicsExtractor": "GuiGraphics",
            "extractRenderState(": "render(",
            "extractBackground(": "renderBackground(",
            "g.centeredText(": "g.drawCenteredString(",
            "g.outline(": "g.renderOutline(",
            "g.text(": "g.drawString(",
            "g.item(": "g.renderItem(",
            "ContainerInput": "ClickType",
            "client.keymapping.v1.KeyMappingHelper": "client.keybinding.v1.KeyBindingHelper",
            "KeyMappingHelper.registerKeyMapping": "KeyBindingHelper.registerKeyBinding",
            "renderer.Lightmap": "renderer.LightTexture",
            "@Mixin(Lightmap.class)": "@Mixin(LightTexture.class)",
            "model.sprite.SpriteId": "model.Material",
            "SpriteId": "Material",
            "CameraRenderState state, PoseStack pose, CallbackInfo ci": "CallbackInfo ci",
            "ChunkPos.pack(": "ChunkPos.asLong(",
            ".pack()": ".toLong()",
            "cf.value().feature()": "cf.feature()",
            '"Camera", "update"': '"Camera", "setup"',
            'client.Camera", "update"': 'client.Camera", "setup"',
            "WORLDGEN_REGISTRIES,\n\t\t\t\t\tRunnable::run).join()": "WORLDGEN_REGISTRIES)",
        }.items():
            s = s.replace(a, b)
        s = s.replace("handleClickType(", "handleInventoryMouseClick(").replace(
            "state.scoreText = null;",
            "if (state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar) avatar.scoreText = null;",
        )
        if name == "Chams.java":
            s = s.replace("renderer.render(be,extra,", "renderer.extractRenderState(be,extra,")
        if name == "GenLevel.java":
            s = s.replace(
                "implements WorldGenLevel {",
                "implements WorldGenLevel { public float getShade(net.minecraft.core.Direction side, boolean shade) { return 1f; }",
            ).replace(
                "new LevelData() {",
                "new LevelData() { public void setRaining(boolean value) {} public long getDayTime() {return 0L;} public boolean isRaining(){return false;} public boolean isThundering(){return false;}",
            )
        if name == "CameraMixin.java":
            s = s.replace('"alignWithEntity"', '"setup"').replace('"update"', '"setup"').replace(
                "DeltaTracker delta, CallbackInfo ci", "CallbackInfo ci"
            )
        if "scanner" in s:
            s = re.sub(r"\b(centre|pos|at|getPos\(\))\.([xz])\(\)", r"\1.\2", s)
    return s


@memoize
def classpath(ver):
    cp = sp.check_output([jdk / "java", "check/Classpath.java", ver], text=True).replace("\\", "/").split(";")
    if ver.startswith("26.1-"):
        # Use Loader 0.19.5 and its ASM/Mixin libraries, retaining 26.1's own game and LWJGL.
        def loader(lib):
            return "/net/fabricmc/" in lib or "/org/ow2/asm/" in lib

        cp = [lib for lib in cp if not loader(lib)] + [lib for lib in classpath("26.3-0.19.5") if loader(lib)]
    return cp


def loom(d):
    modmenu = d / "modmenu.jar"
    if not modmenu.exists():
        url.urlretrieve(
            "https://maven.terraformersmc.com/releases/com/terraformersmc/modmenu/17.0.0/modmenu-17.0.0.jar",
            modmenu,
        )
    if (
        sha256(modmenu.read_bytes()).hexdigest()
        != "95f2c9571ca4a1e30d473783ed909c6b9d997b0b3e1418ea189cad73282c5128"
    ):
        raise ValueError("Unexpected Mod Menu 17.0.0 artifact")
    for f in ("build.gradle", "settings.gradle"):
        shutil.copyfile(root / "compat" / f, d / f)
    if (d / "resources").exists():
        shutil.rmtree(d / "resources")
    shutil.copytree("src/main/resources", d / "resources")
    for f in (d / "resources").glob("*.json"):
        data = f.read_text().replace("JAVA_25", "JAVA_21")
        if f.name == "fabric.mod.json":
            m = json.loads(data)
            m["version"] = version + "+mc1.21.11"
            m["depends"].update(java=">=21", minecraft="1.21.11", fabricloader=">=0.19.3")
            data = json.dumps(m, indent=2)
        f.write_text(data)
    grad = next((Path.home() / ".gradle/wrapper/dists/gradle-9.4.1-bin").rglob("gradle.bat"))
    with open(d / "errors", "w") as err:
        sp.check_call(
            [str(grad), "--offline", "-PbetaVersion=" + version + "+mc1.21.11", "remapJar"],
            cwd=d,
            env=dict(os.environ, JAVA_HOME=str(jdk.parent)),
            stdout=err,
            stderr=sp.STDOUT,
        )


def run(v):
    ver, api = {
        "1.21.11": ("1.21.11-0.19.3", "0.141.4+1.21.11"),
        "26.1": ("26.1-0.18.5", "0.145.1+26.1"),
        "26.2": ("26.2-0.19.5", "0.161.0+26.2"),
        "26.3": ("26.3-0.19.5", "0.169.0+26.3"),
    }[v]
    d = root / ".build" / v
    d.mkdir(exist_ok=True, parents=True)
    src = d / "src"
    if src.exists():
        shutil.rmtree(src)
    shutil.copytree("src/main/java", src)
    if v != "26.3":
        for f in src.rglob("*.java"):
            s = f.read_text()
            f.write_text(older_renderer(adapt(s, f.name, v), f.name, v))

    fab = d / "fabric-api.jar"
    if not fab.exists():
        name = "fabric-api-" + api + ".jar"
        local = list((cache / "net.fabricmc.fabric-api/fabric-api" / api).glob("*/" + name))
        if local:
            shutil.copyfile(local[0], fab)
        else:
            url.urlretrieve(
                "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/" + api + "/" + name, fab
            )
    if v == "1.21.11":
        loom(d)
        return verify(v, d, d / "build/libs" / ("mirage-" + version + "+mc" + v + ".jar"), fab, ver)
    if (d / "META-INF/jars").exists():
        shutil.rmtree(d / "META-INF/jars")
    with zipfile.ZipFile(fab) as z:
        for n in z.namelist():
            if n.endswith(".jar"):
                z.extract(n, d)
    game = meta / "versions" / ver / (ver + ".jar")
    modmenu = Path(os.environ["MODMENU_JAR"]).resolve(strict=True)
    cp = [Path(x) for x in classpath(ver)] + list((d / "META-INF/jars").glob("*.jar")) + [modmenu]
    # Compile against the same MixinExtras that Fabric Loader supplies at runtime.
    loader = next(p for p in cp if p.name.startswith("fabric-loader-"))
    with zipfile.ZipFile(loader) as archive:
        extras = next(n for n in archive.namelist() if "mixinextras" in n.lower() and n.endswith(".jar"))
        (d / "mixinextras.jar").write_bytes(archive.read(extras))
    cp.append(d / "mixinextras.jar")
    classes = d / "classes"
    if classes.exists():
        shutil.rmtree(classes)
    classes.mkdir()
    (d / "args").write_text(
        '-encoding UTF-8 -proc:none -Xmaxerrs 1500 -d "'
        + classes.as_posix()
        + '" -cp "'
        + ";".join(Path(p).as_posix() for p in cp)
        + '"\n'
        + "\n".join('"' + f.as_posix() + '"' for f in src.rglob("*.java"))
    )
    with open(d / "errors", "w") as err:
        rc = sp.call([jdk / "javac", "@" + str(d / "args")], stderr=err)
    print(v, rc, (d / "errors").read_text(errors="replace")[-150:])
    if rc:
        raise RuntimeError(d / "errors")
    return package(v, d, classes, game, fab)


def package(v, d, classes, game, fab):
    resources = Path("src/main/resources")
    jar = d / ("mirage-" + version + "+mc" + v + ".jar")
    with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED) as z:
        for f in classes.rglob("*.class"):
            z.write(f, f.relative_to(classes))
        for f in resources.rglob("*"):
            if not f.is_file():
                continue
            data = f.read_bytes()
            if f.name == "fabric.mod.json":
                m = json.loads(data)
                m["depends"]["minecraft"] = v
                m["depends"]["fabricloader"] = ">=0.19.5"
                m["version"] = version + "+mc" + v
                data = json.dumps(m, indent=2).encode()
            z.writestr(f.relative_to(resources).as_posix(), data)
    with zipfile.ZipFile(jar) as z:
        assert not z.testzip() and json.loads(z.read("fabric.mod.json"))["depends"]["minecraft"] == v
    return verify(v, d, jar, fab, game.stem)


def intermediary_test(s):
    # Production 1.21.11 runs intermediary names. Translate reflection strings in the test only.
    tiny = next((Path.home() / ".gradle/caches/fabric-loom/1.21.11").glob("*/mappings.tiny"))
    classes = {}
    methods = {}
    for line in tiny.read_text().splitlines()[1:]:
        cols = line.split("\t")
        if cols[0] == "c":
            owner = cols[-1].replace("/", ".")
            classes[owner] = cols[-2].replace("/", ".")
        elif cols[:2] == ["", "m"]:
            methods.setdefault((owner, cols[-1]), set()).add(cols[-2])

    def translate(m):
        owner = (
            m[1].strip('"')
            if m[1] != "inventory"
            else "net.minecraft.client.gui.screens.inventory.AbstractContainerScreen"
        )
        # Inherited method mappings are attached to the declaring interface/base.
        base = {
            "BucketItem": "net.minecraft.world.item.DispensibleContainerItem",
            "SubmitNodeCollection": "net.minecraft.client.renderer.OrderedSubmitNodeCollector",
            "LevelRenderer": "java.lang.AutoCloseable",
            "ClientPacketListener": "net.minecraft.network.protocol.game.ClientGamePacketListener",
            "ClientCommonPacketListenerImpl": "net.minecraft.network.protocol.common.ClientCommonPacketListener",
            "KeyboardInput": "net.minecraft.client.player.ClientInput",
            "EntityHitboxDebugRenderer": "net.minecraft.client.renderer.debug.DebugRenderer$SimpleDebugRenderer",
            "AbstractContainerScreen": "net.minecraft.client.gui.screens.inventory.MenuAccess",
        }
        if owner.endswith(".AbstractContainerScreen"):
            if m[2]=="onClose": owner="net.minecraft.client.gui.screens.Screen"
            if m[2]=="render": owner="net.minecraft.client.gui.components.Renderable"
        names = methods.get((owner, m[2])) or methods.get((base.get(owner.split(".")[-1],""), m[2]), {m[2]})
        return "check(cl, " + m[1] + ', "' + "|".join(sorted(names)) + '"'

    s = re.sub(r'check\(cl, ("net\.minecraft\.[^"]+"|inventory), "([^"]+)"', translate, s)
    s = s.replace(
        "m.getName().equals(targetMethod)",
        'java.util.Arrays.asList(targetMethod.split("[|]")).contains(m.getName())',
    )
    return re.sub(r'"(net\.minecraft\.[^"]+)"', lambda m: '"' + classes[m[1]] + '"', s)


def verify(v, d, jar, fab, ver):
    cp = ";".join(classpath(ver))
    test = d / "MixinCheck.java"
    code = older_renderer(Path("check/mixin/src/mixincheck/MixinCheck.java").read_text(), test.name, v)
    test.write_text(intermediary_test(code) if v == "1.21.11" else code)
    sp.check_call([jdk / "javac", "--release", "21", "-proc:none", "-cp", cp, "-d", str(d), str(test)])
    with zipfile.ZipFile(d / "check.jar", "w") as z:
        z.write(d / "mixincheck/MixinCheck.class", "mixincheck/MixinCheck.class")
        z.write("check/mixin/resources/fabric.mod.json", "fabric.mod.json")
    args = [
        '-cp "' + cp + '"',
        '"-Dfabric.addMods=' + ";".join(p.as_posix() for p in (jar, fab, d / "check.jar")) + '"',
        "-Dfabric.noGui=true",
    ]
    (d / "run.args").write_text("\n".join(args))
    with open(d / "test.log", "w") as log:
        java = next((meta / "java_versions").glob("zulu21*/bin/java.exe")) if v == "1.21.11" else jdk / "java"
        rc = sp.call(
            [
                java,
                "@run.args",
                "net.fabricmc.loader.impl.launch.knot.KnotClient",
                "--version",
                v,
                "--accessToken",
                "0",
                "--gameDir",
                ".",
            ],
            cwd=d,
            stdout=log,
            stderr=sp.STDOUT,
            timeout=120,
        )
    report = (d / "test.log").read_text(errors="replace")
    print(v, report[-200:])
    expected = 112 if v == "26.3" else 114
    if rc or f"MIXIN CHECK: {expected} passed, 0 failed" not in report:
        raise RuntimeError(d / "test.log")

    with zipfile.ZipFile(jar) as archive:
        m = json.loads(archive.read("fabric.mod.json"))
        if archive.testzip() or m["version"] != version + "+mc" + v or m["depends"]["minecraft"] != v:
            raise ValueError("Invalid beta metadata or corrupt archive")
        for f in (
            "Mirage",
            "render/Chams",
            "scanner/TrialTracker",
            "scanner/StructureFinder",
            "scanner/seed/SeedOres",
        ):
            data = archive.read("com/corne/mirage/" + f + ".class")
            if int.from_bytes(data[6:8], "big") != (65 if v == "1.21.11" else 69):
                raise ValueError(f)
    return jar


if __name__ == "__main__":
    (root / ".build").mkdir(exist_ok=True)
    targets = sys.argv[1:] or ["1.21.11", "26.1", "26.2", "26.3"]
    files = [run(v) for v in targets]
    out = root / "out" / version
    out.mkdir(parents=True, exist_ok=True)
    for jar in files:
        dest = out / jar.name
        shutil.copyfile(jar, dest)
        if dest.read_bytes() != jar.read_bytes():
            raise IOError(dest)
        print(dest, sha256(dest.read_bytes()).hexdigest())
