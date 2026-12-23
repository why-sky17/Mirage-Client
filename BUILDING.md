# Building Mirage

The beta build script targets Windows and uses a populated Modrinth App installation. It includes the scanner sources under `src/main/java/com/corne/mirage/scanner`. Earlier versions use the compatibility templates in `compat`.

## Prerequisites

- Python 3.10 or later and JDK 25. Set `JAVA_HOME` to the JDK directory.
- Set `MODMENU_JAR` to the absolute path of a Mod Menu 21 jar for Minecraft 26.3. It is a compile-time dependency for the 26.x builds.
- Launch the relevant Fabric versions once in Modrinth App to populate its metadata and libraries under `%APPDATA%/ModrinthApp/meta`. The build reads the following exact version directories.

| Target | Modrinth metadata |
| --- | --- |
| 1.21.11 | 1.21.11-0.19.3 |
| 26.1 | 26.1-0.18.5 and 26.3-0.19.5 |
| 26.2 | 26.2-0.19.5 |
| 26.3 | 26.3-0.19.5 |

The 26.1 build takes its loader libraries from the 26.3 profile. The 1.21.11 build also needs Modrinth's Zulu 21 runtime, Gradle 9.4.1 in the wrapper cache, and a populated Gradle cache for the offline Fabric Loom build. Its dependencies are listed in [compat/build.gradle](compat/build.gradle). The script can use cached Fabric API jars or fetch them from Fabric Maven.

## Commands

From the repository root in PowerShell, run one target first.

```powershell
python -X utf8 fabric-release.py 26.3
```

Omit the version to build all four targets. The script runs headless mixin checks, validates jar metadata and class versions, and writes the jars to `out/0.9.2.5-beta/`. These checks do not exercise gameplay or GPU rendering.
