import sys
from pathlib import Path, PurePosixPath
from zipfile import ZipFile


ABI_TARGETS = {
    "arm64-v8a": (2, 183),
    "armeabi-v7a": (1, 40),
    "x86": (1, 3),
    "x86_64": (2, 62),
}


def check_apks(directory: Path, local: bool = False, variant: str = "debug") -> None:
    expected = {f"app-{abi}-{variant}.apk": {abi} for abi in ABI_TARGETS}
    expected[f"app-universal-{variant}.apk"] = set(ABI_TARGETS)
    if local:
        expected = {f"app-armeabi-v7a-{variant}.apk": {"armeabi-v7a"}}
    actual = {apk.name for apk in directory.glob("*.apk")}
    if actual != expected.keys():
        raise ValueError(f"Expected {sorted(expected)}, found {sorted(actual)}")

    for name, architectures in expected.items():
        with ZipFile(directory / name) as apk:
            native_entries = [
                PurePosixPath(entry) for entry in apk.namelist()
                if entry.startswith("lib/") and entry.endswith(".so")
            ]
            native_architectures = {entry.parts[1] for entry in native_entries}
            if native_architectures != architectures:
                raise ValueError(f"{name}: expected {sorted(architectures)}, found {sorted(native_architectures)}")

            for abi in architectures:
                with apk.open(f"lib/{abi}/libaltvos.so") as library:
                    header = library.read(20)
                elf_class, elf_machine = ABI_TARGETS[abi]
                if (header[:4] != b"\x7fELF" or header[4:6] != bytes([elf_class, 1])
                        or int.from_bytes(header[18:20], "little") != elf_machine):
                    raise ValueError(f"{name}: libaltvos.so has the wrong ELF format for {abi}")
        print(f"{name}: {', '.join(sorted(architectures))}")


if __name__ == "__main__":
    try:
        check_apks(Path(sys.argv[1]), "--local" in sys.argv[2:], "release" if "--release" in sys.argv[2:] else "debug")
    except (ValueError, KeyError) as error:
        sys.exit(str(error))
