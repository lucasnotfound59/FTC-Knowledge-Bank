#!/usr/bin/env python3
"""Portable project configuration and deterministic ftckb invocation."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

sys.dont_write_bytecode=True
from integration_contract import IntegrationError,capabilities,normalize_profiles,profile_args,versions

CONFIG=".ftckb/project.yaml"
SOURCE="tools/FTC-Knowledge-Bank"
SKILL=".agents/skills/ftc-knowledge-bank/SKILL.md"
BEGIN="<!-- BEGIN FTC-KNOWLEDGE-BANK -->"
END="<!-- END FTC-KNOWLEDGE-BANK -->"


def run(args,cwd=None,check=True,env=None):
    options={"cwd":cwd,"capture_output":True,"text":True,"encoding":"utf-8","errors":"replace"}
    if env is not None:options["env"]=os.environ|env
    result=subprocess.run([str(x) for x in args],**options)
    if check and result.returncode:
        raise IntegrationError(f"{args[0]} failed ({result.returncode}): {result.stderr.strip() or result.stdout.strip()}")
    return result


def git(root,*args,check=True):
    # Read-only Git commands must not refresh index stat data: dry-run promises
    # byte-for-byte immutability of the target, including .git metadata.
    # Required locks for mutating commands remain enabled.
    return run(["git","--no-optional-locks","-C",root,*args],check=check)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def safe_path(root,relative):
    path=Path(relative)
    if path.is_absolute() or ".." in path.parts or not path.parts:
        raise IntegrationError(f"Not a project-relative path: {relative}")
    cursor=root
    for index,part in enumerate(path.parts):
        cursor=cursor/part
        if cursor.is_symlink():
            raise IntegrationError(f"Refusing symlink in managed path: {relative}")
        if index<len(path.parts)-1 and cursor.exists() and not cursor.is_dir():
            raise IntegrationError(f"Managed path parent is not a directory: {relative}")
    return cursor


def project_root(value):
    root=Path(value).resolve(strict=True)
    if Path(git(root,"rev-parse","--show-toplevel").stdout.strip()).resolve()!=root:
        raise IntegrationError("--project must name the Git repository root")
    git(root,"rev-parse","--verify","HEAD")
    if git(root,"ls-files","--unmerged").stdout:
        raise IntegrationError("Resolve the project's merge conflicts before integration")
    return root


def identity(team,season):
    if not isinstance(team,str) or not re.fullmatch(r"[1-9][0-9]*",team):
        raise IntegrationError("An explicit positive team number is required; never use a README example as a default")
    if not isinstance(season,str) or not re.fullmatch(r"[0-9]{4}-[0-9]{4}",season):
        raise IntegrationError("An explicit season is required, in YYYY-YYYY format")
    first,last=map(int,season.split("-"))
    if last!=first+1:
        raise IntegrationError("Season must consist of consecutive years")


def no_duplicate_keys(pairs):
    result={}
    for key,value in pairs:
        if key in result:
            raise IntegrationError(f"Duplicate configuration key: {key}")
        result[key]=value
    return result


def source_versions(source):
    manifest=safe_path(source,".agents/skills/ftckb-integrate/assets/integration.json")
    if not manifest.exists():
        return capabilities(None)
    data=json.loads(manifest.read_text(encoding="utf-8"),object_pairs_hook=no_duplicate_keys)
    if not isinstance(data,dict):
        raise IntegrationError("Integration capability manifest must be an object")
    return capabilities(data)


def load_config(root):
    path=safe_path(root,CONFIG)
    try:
        config=json.loads(path.read_text(encoding="utf-8"),object_pairs_hook=no_duplicate_keys)
    except (ValueError,OSError) as error:
        raise IntegrationError(f"Cannot read {CONFIG}: {error}. Use JSON syntax (valid YAML 1.2).") from error
    if not isinstance(config,dict):
        raise IntegrationError("Project configuration must be an object")
    protocol=versions(config)
    if protocol["schemaVersion"]==2:
        normalize_profiles(config.get("profiles"))
    elif "profiles" in config:
        raise IntegrationError("Protocol v1 does not support profiles; explicitly upgrade before selecting them")
    identity(config.get("team"),config.get("season"))
    source=config.get("source")
    if not isinstance(source,dict) or source.get("path")!=SOURCE:
        raise IntegrationError(f"source.path must be {SOURCE}")
    if not isinstance(source.get("commit"),str) or not re.fullmatch(r"[0-9a-f]{40}",source["commit"]):
        raise IntegrationError("source.commit must be a full 40-character Git commit SHA")
    for key in ("repository","ref"):
        if not isinstance(source.get(key),str) or not source[key].strip():
            raise IntegrationError(f"source.{key} is required")
    hashes=config.get("managedFiles")
    if not isinstance(hashes,dict) or set(hashes)!={SKILL,"AGENTS.md#ftckb"}:
        raise IntegrationError("Invalid managedFiles receipt")
    if any(not isinstance(v,str) or not re.fullmatch(r"[0-9a-f]{64}",v) for v in hashes.values()):
        raise IntegrationError("Invalid managed file digest")
    return config


def agents_block(data):
    start=data.count(BEGIN.encode())
    end=data.count(END.encode())
    if not start and not end:
        return None
    if start!=1 or end!=1:
        raise IntegrationError("AGENTS.md has duplicate or incomplete FTC-KB markers")
    lo=data.index(BEGIN.encode())
    hi=data.index(END.encode())+len(END)
    if hi<=lo:
        raise IntegrationError("AGENTS.md has reversed FTC-KB markers")
    return data[lo:hi]


class WiringError(IntegrationError):
    """Fixed diagnostics suitable for the redacted doctor, prepare and work envelopes."""


MODULE_QUERY=("config","--no-includes","--null","--file",".gitmodules","--get-regexp",r"^submodule\..*\.(path|url)$")


def source_modules(records):
    # NUL-delimited Git output preserves spaces in names and values, and
    # --get-regexp retains duplicates that --get would silently discard.
    modules={}
    for record in records.split("\0"):
        if record:
            key,_,value=record.partition("\n")
            name,_,field=key.rpartition(".")
            modules.setdefault(name,{}).setdefault(field,[]).append(value)
    return [module for module in modules.values() if SOURCE in module.get("path",[])]


def check_module_config(records,repository):
    matches=source_modules(records)
    if len(matches)!=1 or matches[0]["path"]!=[SOURCE]:
        raise WiringError("Expected one unique FTC-KB submodule path in .gitmodules.")
    if matches[0].get("url")!=[repository]:
        raise WiringError("Expected one submodule URL matching the pinned project configuration.")


def check_gitlink(index,commit):
    # A pathspec also selects descendants. One nested gitlink at the right
    # commit is still not the requested submodule. Never echo raw index rows.
    rows=index.splitlines()
    if not rows:
        raise WiringError(f"The index is missing the gitlink for {SOURCE}. Check the parent commit and staged changes. Submodule initialization cannot create a missing gitlink.")
    fields,_,path=rows[0].partition("\t")
    metadata=fields.split()
    if len(rows)!=1 or path!=SOURCE or len(metadata)!=3 or metadata[0]!="160000" or metadata[2]!="0":
        raise WiringError(f"Expected one stage-0 gitlink (mode 160000) at {SOURCE}. Review conflicting paths or merge entries before continuing.")
    if metadata[1]!=commit:
        raise WiringError("The staged gitlink does not match source.commit. Review the intended pin and staged changes together before continuing.")


def module_metadata(root,config):
    safe_path(root,".gitmodules")
    source=config["source"]
    records=git(root,*MODULE_QUERY,check=False)
    if records.returncode:
        raise WiringError("Cannot read the submodule registration from .gitmodules.")
    check_module_config(records.stdout,source["repository"])
    check_gitlink(git(root,"ls-files","--stage","--",SOURCE).stdout,source["commit"])


def can_initialize(source):
    return not source.exists() or (source.is_dir() and not any(source.iterdir()))


def check_pin(root,config):
    module_metadata(root,config)
    source=safe_path(root,SOURCE)
    if not safe_path(source,".git").exists():
        if not can_initialize(source):
            raise WiringError(f"Inspect {SOURCE} and preserve local files before initializing the submodule.")
        raise IntegrationError("Submodule is not initialized; run git submodule update --init -- tools/FTC-Knowledge-Bank")
    if Path(git(source,"rev-parse","--show-toplevel").stdout.strip()).resolve()!=source.resolve():
        raise IntegrationError("Knowledge path is not an independent Git submodule")
    if git(source,"rev-parse","HEAD").stdout.strip()!=config["source"]["commit"]:
        raise IntegrationError("Submodule HEAD does not match source.commit; do not follow main")
    if git(source,"status","--porcelain","--untracked-files=all").stdout:
        raise IntegrationError("Knowledge submodule has local changes; review them before using its pinned rules")
    if not safe_path(source,"knowledge").is_dir():
        raise IntegrationError("Knowledge directory is missing")
    if versions(config)!=source_versions(source):
        raise IntegrationError("Configured protocol versions do not match pinned source capabilities")
    return source


def check_managed(root,config):
    skill=safe_path(root,SKILL)
    agents=safe_path(root,"AGENTS.md")
    if not skill.is_file() or digest(skill.read_bytes())!=config["managedFiles"][SKILL]:
        raise IntegrationError("Project Skill is missing or locally modified")
    block=agents_block(agents.read_bytes()) if agents.is_file() else None
    if block is None or digest(block)!=config["managedFiles"]["AGENTS.md#ftckb"]:
        raise IntegrationError("AGENTS.md managed block is missing or locally modified")


def validator(source):
    try:
        from jsonschema import Draft7Validator
        from jsonschema.exceptions import SchemaError
    except ImportError as error:
        raise IntegrationError("jsonschema is required: use a Python venv and pip install 'jsonschema>=4.18,<5'") from error
    schema=json.loads(safe_path(source,"docs/kernel-contract.schema.json").read_text(encoding="utf-8"))
    try:
        Draft7Validator.check_schema(schema)
    except SchemaError:
        raise WiringError("The pinned kernel JSON Schema is invalid. Review the selected source commit.") from None
    return Draft7Validator(schema)


def launcher(source,windows=None):
    windows=os.name=="nt" if windows is None else windows
    path=source/"apps/knowledge-cli/build/install/ftckb/bin"/("ftckb.bat" if windows else "ftckb")
    return [str(path)] if windows else ["sh",str(path)]


def build_cli(source,commit):
    stamp=source/"apps/knowledge-cli/build/ftckb-integration-commit"
    command=launcher(source)
    main=source/"apps/knowledge-cli/build/install/ftckb/lib/knowledge-cli.jar"
    if Path(command[-1]).is_file() and main.is_file() and stamp.is_file() and stamp.read_text().strip()==commit:
        return
    wrapper=[str(source/"gradlew.bat")] if os.name=="nt" else ["sh",str(source/"gradlew")]
    result=subprocess.run(wrapper+[":apps:knowledge-cli:installDist","--console=plain"],cwd=source,
                          stdout=sys.stderr,stderr=sys.stderr)
    if result.returncode:
        raise IntegrationError("CLI build failed; installed files are retained. Fix JDK/network/cache access, then rerun the same installation or verify.py.")
    if not Path(command[-1]).is_file():
        raise IntegrationError("Build succeeded but the ftckb launcher is missing")
    stamp.write_text(commit+"\n",encoding="utf-8")


def kernel(source,config,command,root,diff=None,work_mode="normal",env=None,diagnostic_sink=None,observation_sink=None):
    protocol=versions(config)
    args=launcher(source)+[command]
    if command=="validate":
        args+=[str(source/"knowledge")]
    elif command=="resolve":
        args+=[str(source/"knowledge"),"--team",config["team"],"--season",config["season"]]
    elif command=="check":
        args+=[str(root),"--knowledge",str(source/"knowledge"),"--team",config["team"],"--season",config["season"]]
        if diff is not None:
            args+=["--diff",str(Path(diff).resolve(strict=True))]
    else:
        raise IntegrationError(f"Unsupported kernel command: {command}")
    if command in ("resolve","check") and protocol["kernelSchemaVersion"]==2:
        args+=profile_args(config)
    # The work mode is per invocation only: it is forwarded but never written to the
    # stored project configuration, and normal calls omit the flag for compatibility.
    if work_mode!="normal":
        args+=["--work-mode",work_mode]
    options={"cwd":root,"check":False}
    if env is not None:options["env"]=env
    result=run(args+["--json"],**options)
    if observation_sink is not None:observation_sink({"completed":True,"exitCode":result.returncode})
    if diagnostic_sink is not None:diagnostic_sink(result.stderr)
    try:
        payload=json.loads(result.stdout)
    except ValueError as error:
        raise IntegrationError(f"{command} did not return JSON (exit {result.returncode}): {result.stderr.strip()}") from error
    errors=list(validator(source).iter_errors(payload))
    if errors:
        raise IntegrationError(f"{command} violates kernel JSON Schema: {errors[0].message}")
    if payload.get("schemaVersion")!=protocol["kernelSchemaVersion"] or payload.get("command")!=command:
        raise IntegrationError("Unsupported kernel version or mismatched command")
    if "error" in payload:
        expected=64 if payload["error"]["code"]=="usage" else 2
    else:
        if command in ("resolve","check"):
            if payload.get("workMode","normal")!=work_mode:
                raise IntegrationError("Kernel response does not report the requested work mode")
            if (payload.get("team"),payload.get("season"))!=(config["team"],config["season"]):
                raise IntegrationError("Kernel response does not match the configured team and season")
            if protocol["kernelSchemaVersion"]==2 and payload.get("profiles")!=normalize_profiles(config.get("profiles")):
                raise IntegrationError("Kernel response does not match the configured normalized profiles")
        issues=payload["conflicts"] if command=="resolve" else payload["violations"]
        if payload["ok"]!=(len(issues)==0):
            raise IntegrationError("Kernel ok field contradicts reported conflicts/violations")
        expected=0 if payload["ok"] else (1 if command=="check" else 2)
    if result.returncode!=expected:
        raise IntegrationError(f"{command} JSON and exit code disagree: expected {expected}, got {result.returncode}")
    return result.returncode,payload


def main(argv=None):
    argv=list(sys.argv[1:] if argv is None else argv)
    if argv and argv[0]=="doctor":
        from project_doctor import main as doctor_main
        return doctor_main(argv[1:])
    if argv and argv[0]=="work":
        from work_receipt import main as work_main
        return work_main(argv[1:])
    if argv and argv[0]=="dashboard":
        from dashboard_connection import main as dashboard_main
        return dashboard_main(argv[1:])
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command",choices=["validate","resolve","check"])
    parser.add_argument("--project",required=True)
    parser.add_argument("--diff")
    parser.add_argument("--work-mode",choices=["normal","test","dev"])
    args=parser.parse_args(argv)
    try:
        if args.diff and args.command!="check":
            raise IntegrationError("--diff is only supported for check")
        if args.work_mode and args.command=="validate":
            raise IntegrationError("--work-mode is only supported for resolve and check")
        if args.command=="check" and args.work_mode=="dev" and not args.diff:
            raise IntegrationError("--work-mode dev requires --diff FILE")
        root=project_root(args.project)
        config=load_config(root)
        source=check_pin(root,config)
        check_managed(root,config)
        validator(source)
        build_cli(source,config["source"]["commit"])
        code,payload=kernel(source,config,args.command,root,args.diff,args.work_mode or "normal")
        print(json.dumps(payload,ensure_ascii=False))
        return code
    except (IntegrationError,OSError,ValueError) as error:
        print(json.dumps({"integrationOk":False,"error":str(error)},ensure_ascii=False))
        return 2


if __name__=="__main__":
    sys.exit(main())
