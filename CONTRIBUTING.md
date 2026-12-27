# Contributing to KiteFont

KiteFont is a font library for Kotlin Multiplatform. This file holds the rules for a change and the commands to run before a commit.

## The gate

Every change must pass these commands:

```sh
./kotlin build -p jvm
./kotlin test -p jvm
./kotlin check abi
```

A Kotlin/Native build starts one compiler process for each target, and each process can use 3 GB of memory. Build only the platforms that your change touches, one module and one platform for each call:

```sh
./kotlin task :kitefont:compileMacosArm64Release
```

## Public API

Every module uses the explicit API mode of Kotlin, so each public declaration states its visibility and its type.

The committed dumps in `<module>/api` record the public API. `./kotlin check abi` fails when the code and the JVM dump differ.

1. Change the public declaration.
2. Run `./kotlin do updateAbi`.
3. Commit the changed dump with the code.

The klib dump covers the native and web platforms. Compile each platform first, then run `./kotlin do updateKlibAbi` and `./kotlin check klibAbi`.

## Docs

The pages are in `docs`. Their longer code examples are copies of `samples/src/Guide.kt`. `./kotlin test -p jvm` runs them and checks the copies.

The two Compose examples in `docs/draw-text.md` are the exception, because `samples` has no Compose. No test compiles them. After a change to `KitePath`, `KiteShaper` or `outline`, compare them with the SVG example beside them.

The pictures in `docs/images` come from `samples/src/Pictures.kt`. After a change to the shapes or the places of glyphs, write the pictures again:

```sh
KITEFONT_RECORD_IMAGES=1 ./kotlin test -p jvm -m samples
```

Build the pages before you commit them:

```sh
pip install -r docs/requirements.txt
mkdocs build --strict -d build/site
```

## Versions

- Kotlin: `settings.kotlin.version` in `library.module-template.yaml` and in each `build-plugins/*/module.yaml`.
- Kotlin Toolchain: `kotlin_cli_version` in the `kotlin` script. Change it with `./kotlin update`.
- Libraries: `libs.versions.toml`.

## A release

`kar-publish` packs the library as a Kotlin Archive (KAR). Its folder in `build-plugins` is a copy of [kar-publish](https://github.com/yuroyami/kar-publish), so change it there. Only a Mac builds every platform.

- `./kotlin do publishKarToMavenLocal -m kitefont` installs the library in Maven Local, for a try in another project.
- `./kotlin do publishKarToMavenCentral -m kitefont` signs and uploads it.
- A published GitHub release with the tag `v` and the version does the same in `publish.yml`. Use one of the two ways, not both.

## Commits

- Write the commit message in lower case.
- A commit that solves an issue ends with a `Closes #N` line, one line for each issue.
- Work on `main`.

## Plans

Plans, audits and task lists live in the [issues](https://github.com/yuroyami/KiteFont/issues), not in files.
