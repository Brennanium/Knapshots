#!/usr/bin/env python3
"""Verify a Knapshots Central bundle offline, including signatures against a supplied public keyring."""
import argparse
import hashlib
import io
import json
import pathlib
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

MODULES = (
    "knapshots-snapshots", "knapshots-junit", "knapshots-compiler", "knapshots-compiler-gradle",
    "knapshots-bytecode", "knapshots-ksp", "knapshots-editor", "knapshots-editor-junit",
    "knapshots-ide-runner", "knapshots-compatibility", "knapshots-gradle-plugin",
)
MARKERS = ("io.github.brennanium.knapshots", "io.github.brennanium.knapshots.compatibility")
NS = {"m": "http://maven.apache.org/POM/4.0.0"}


def verify(path, version, keyring, candidate_repository=None):
    if version.upper().endswith("-SNAPSHOT") or not version or "/" in version or "\\" in version:
        raise ValueError("A Central bundle requires a non-snapshot version.")
    with zipfile.ZipFile(path) as bundle:
        names_list = [item.filename for item in bundle.infolist() if not item.is_dir()]
        names = set(names_list)
        if len(names) != len(names_list):
            raise ValueError("Bundle contains duplicate paths.")
        for name in names:
            parts = pathlib.PurePosixPath(name).parts
            if name.startswith("/") or ".." in parts or "\\" in name or "maven-metadata" in name:
                raise ValueError(f"Unexpected bundle path: {name}")
        pom_paths = set()
        coordinates = {}
        expected_artifacts = set()
        optional_metadata = set()
        for module in MODULES:
            base = f"io/github/brennanium/{module}/{version}/{module}-{version}"
            pom_paths.add(base + ".pom")
            coordinates[base + ".pom"] = ("io.github.brennanium", module, version)
            optional_metadata.add(base + ".module")
            for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar"):
                expected_artifacts.add(base + suffix)
                if base + suffix not in names:
                    raise ValueError(f"Missing artifact: {base + suffix}")
            with zipfile.ZipFile(io.BytesIO(bundle.read(base + "-javadoc.jar"))) as docs:
                if not any(n.startswith(module + "/") and n.endswith(".html") for n in docs.namelist()):
                    raise ValueError(f"No API pages in {module} documentation JAR.")
        for marker in MARKERS:
            artifact = marker + ".gradle.plugin"
            group = marker.replace(".", "/")
            marker_pom = f"{group}/{artifact}/{version}/{artifact}-{version}.pom"
            pom_paths.add(marker_pom)
            expected_artifacts.add(marker_pom)
            coordinates[marker_pom] = (marker, artifact, version)
        actual_poms = {n for n in names if n.endswith(".pom")}
        if actual_poms != pom_paths:
            raise ValueError(f"Unexpected or missing POMs: {sorted(actual_poms ^ pom_paths)}")
        for name in sorted(pom_paths):
            pom = ET.fromstring(bundle.read(name))
            actual = tuple(pom.findtext("m:" + part, default="", namespaces=NS) for part in ("groupId", "artifactId", "version"))
            if actual != coordinates[name]:
                raise ValueError(f"Incorrect POM coordinates in {name}: {actual}")
            for element in ("name", "description", "url", "licenses/license", "developers/developer", "scm/url"):
                query = "/".join("m:" + part for part in element.split("/"))
                if pom.find(query, NS) is None:
                    raise ValueError(f"Missing {element} in {name}")
            for dependency in pom.findall("m:dependencies/m:dependency", NS):
                value = dependency.findtext("m:version", default="", namespaces=NS)
                if value.upper().endswith("-SNAPSHOT"):
                    raise ValueError(f"Snapshot dependency in {name}: {value}")
        for name in sorted(n for n in names if n.endswith(".module")):
            metadata = json.loads(bundle.read(name))
            for variant in metadata.get("variants", []):
                files = variant.get("files", [])
                file_names = [entry["name"] for entry in files]
                if len(file_names) != len(set(file_names)):
                    raise ValueError(f"Duplicate files in Gradle metadata variant {variant.get('name')}: {name}")
                for entry in files:
                    filename = entry["name"]
                    if pathlib.PurePosixPath(filename).name != filename or entry.get("url") != filename:
                        raise ValueError(f"Unexpected Gradle metadata file reference in {name}: {filename}")
                    artifact = str(pathlib.PurePosixPath(name).parent / filename)
                    if artifact not in names:
                        raise ValueError(f"Missing Gradle metadata artifact: {artifact}")
                    data = bundle.read(artifact)
                    if entry.get("size") != len(data) or entry.get("sha256") != hashlib.sha256(data).hexdigest():
                        raise ValueError(f"Incorrect Gradle metadata checksum or size: {artifact}")
        artifacts = sorted(n for n in names if n.endswith((".pom", ".jar", ".module")))
        if not expected_artifacts.issubset(artifacts) or set(artifacts) - expected_artifacts - optional_metadata:
            raise ValueError("Bundle contains unexpected or missing artifacts.")
        permitted = set(artifacts)
        for artifact in artifacts:
            permitted.update(artifact + suffix for suffix in (".asc", ".md5", ".sha1", ".sha256", ".sha512"))
        if names - permitted:
            raise ValueError(f"Unexpected bundle files: {sorted(names - permitted)}")
        with tempfile.TemporaryDirectory(prefix="knapshots-bundle-check-") as tmp:
            data_file = pathlib.Path(tmp) / "artifact"
            signature_file = pathlib.Path(tmp) / "artifact.asc"
            for name in artifacts:
                data = bundle.read(name)
                if candidate_repository is not None:
                    candidate = candidate_repository / pathlib.PurePosixPath(name)
                    if not candidate.is_file() or hashlib.sha256(candidate.read_bytes()).digest() != hashlib.sha256(data).digest():
                        raise ValueError(f"Artifact differs from the tested candidate: {name}")
                for algorithm in ("md5", "sha1", "sha256", "sha512"):
                    checksum = name + "." + algorithm
                    if checksum not in names:
                        if algorithm in ("md5", "sha1"):
                            raise ValueError(f"Missing {algorithm} checksum: {name}")
                    elif bundle.read(checksum).decode("ascii").strip().lower() != hashlib.new(algorithm, data).hexdigest():
                        raise ValueError(f"Invalid {algorithm} checksum: {name}")
                signature = name + ".asc"
                if signature not in names:
                    raise ValueError(f"Missing signature: {name}")
                data_file.write_bytes(data)
                signature_file.write_bytes(bundle.read(signature))
                result = subprocess.run(["gpgv", "--keyring", str(keyring), str(signature_file), str(data_file)], capture_output=True)
                if result.returncode:
                    raise ValueError(f"Invalid or untrusted signature: {name}")
        runner = f"io/github/brennanium/knapshots-ide-runner/{version}/knapshots-ide-runner-{version}.jar"
        with zipfile.ZipFile(io.BytesIO(bundle.read(runner))) as jar:
            adapter = jar.read("dev/knapshots/testing/ide/editor-adapter.zip")
            with zipfile.ZipFile(io.BytesIO(adapter)) as plugin:
                jars = [n for n in plugin.namelist() if "/lib/" in n and n.endswith(".jar")]
                found = False
                for nested in jars:
                    with zipfile.ZipFile(io.BytesIO(plugin.read(nested))) as inner:
                        if "META-INF/plugin.xml" in inner.namelist() and b"<id>dev.knapshots.intellij</id>" in inner.read("META-INF/plugin.xml"):
                            found = True
                if not found:
                    raise ValueError("The runner does not contain the Knapshots IDE adapter.")
        return len(artifacts)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=pathlib.Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--keyring", required=True, type=pathlib.Path, help="Exported public keyring to trust for signatures")
    parser.add_argument("--candidate-repository", type=pathlib.Path, help="Local Maven repository containing the exact tested candidate")
    args = parser.parse_args()
    try:
        count = verify(args.bundle, args.version, args.keyring.resolve(), args.candidate_repository)
    except (ValueError, KeyError, OSError, zipfile.BadZipFile, ET.ParseError) as error:
        parser.exit(1, f"Bundle verification failed: {error}\n")
    match = "; all artifacts match the tested candidate" if args.candidate_repository else ""
    print(f"Verified {count} signed artifacts, checksums, POMs, API docs, and the bundled IDE adapter{match}.")


if __name__ == "__main__":
    main()
