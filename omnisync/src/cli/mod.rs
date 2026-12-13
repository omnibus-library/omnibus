//! The `omnisync` subcommands: `align` (the worker protocol), `eval`
//! (scoring a run against reference word timings) and `abridge` (cutting
//! the full fixture's reference for the abridged check). Flags are parsed by hand, like the other
//! dev binaries in the workspace; each subcommand writes to the `out` it is
//! given so tests can read what it printed.

pub mod abridge;
pub mod align;
pub mod eval;

use std::collections::HashMap;
use std::io::Write;
use std::path::{Path, PathBuf};

use anyhow::Context;

use crate::bundle::{verify, BundleManifest, MODEL, TOKENS};
use crate::model::{init_runtime, Model};
use crate::tokenizer::Tokenizer;
use crate::OmnisyncError;

const USAGE: &str = "\
usage: omnisync <command> [flags]

  align   --manifest <json> --model <dir> [--threads <n>]
          align a map; prints progress, segment and summary JSON lines
  eval    --segments <jsonl> --reference <jsonl> --manifest <json> [--check]
          [--after-cuts <json>]
          score segments against reference word timings
  abridge --plan <json> --reference <jsonl> --out-reference <jsonl>
          cut a reference by a plan; prints what to keep of each file
";

/// Run `args` (without the program name); returns the exit code.
pub fn main_with(args: &[String], out: &mut dyn Write) -> i32 {
    let Some((command, rest)) = args.split_first() else {
        eprint!("{USAGE}");
        return 2;
    };
    let flags = match Flags::parse(rest) {
        Ok(f) => f,
        Err(e) => {
            eprintln!("omnisync: {e}\n{USAGE}");
            return 2;
        }
    };
    let result = match command.as_str() {
        "align" => return align::main(&flags, out),
        "eval" => eval::main(&flags, out),
        "abridge" => abridge::main(&flags, out),
        "-h" | "--help" | "help" => {
            print!("{USAGE}");
            return 0;
        }
        other => {
            eprintln!("omnisync: unknown command {other}\n{USAGE}");
            return 2;
        }
    };
    match result {
        Ok(code) => code,
        Err(e) => {
            eprintln!("omnisync {command}: {e:#}");
            1
        }
    }
}

/// `--name value` pairs and bare `--switch`es.
#[derive(Debug, Default)]
pub struct Flags {
    values: HashMap<String, String>,
    switches: Vec<String>,
}

/// Flags that take no value.
const SWITCHES: &[&str] = &["check"];

impl Flags {
    fn parse(args: &[String]) -> Result<Self, String> {
        let mut flags = Flags::default();
        let mut it = args.iter();
        while let Some(a) = it.next() {
            let name = a
                .strip_prefix("--")
                .ok_or_else(|| format!("unexpected argument {a}"))?;
            if SWITCHES.contains(&name) {
                flags.switches.push(name.to_string());
                continue;
            }
            let value = it.next().ok_or_else(|| format!("--{name} needs a value"))?;
            flags.values.insert(name.to_string(), value.clone());
        }
        Ok(flags)
    }

    /// A flag's value, if given.
    pub fn get(&self, name: &str) -> Option<&str> {
        self.values.get(name).map(String::as_str)
    }

    /// A required path flag.
    pub fn path(&self, name: &str) -> anyhow::Result<PathBuf> {
        self.get(name)
            .map(PathBuf::from)
            .with_context(|| format!("--{name} is required"))
    }

    /// A numeric flag, or `default`.
    pub fn number<T: std::str::FromStr>(&self, name: &str, default: T) -> anyhow::Result<T> {
        match self.get(name) {
            None => Ok(default),
            Some(v) => v
                .parse()
                .ok()
                .with_context(|| format!("--{name}: {v} isn't a number")),
        }
    }

    /// Whether a switch was given.
    pub fn on(&self, name: &str) -> bool {
        self.switches.iter().any(|s| s == name)
    }
}

/// A checked bundle, its tokenizer and a loaded model session.
pub fn load_engine(
    dir: &Path,
    threads: usize,
) -> anyhow::Result<(BundleManifest, Tokenizer, Model)> {
    let bundle = verify(dir)?;
    let tokenizer = Tokenizer::load(&dir.join(TOKENS))?;
    let env = init_runtime().map_err(|e| OmnisyncError::Runtime(format!("{e:#}")))?;
    let model = Model::load(
        &env,
        &dir.join(MODEL),
        threads,
        bundle.frame_rate,
        tokenizer.len() + 1,
    )
    .map_err(|e| OmnisyncError::Runtime(format!("{e:#}")))?;
    Ok((bundle, tokenizer, model))
}

/// Read and parse a manifest file.
pub fn read_manifest(
    path: &Path,
) -> Result<omnibus_shared::omnisync::protocol::AlignManifest, OmnisyncError> {
    let text = std::fs::read_to_string(path).map_err(|e| OmnisyncError::Manifest(e.to_string()))?;
    serde_json::from_str(&text).map_err(|e| OmnisyncError::Manifest(e.to_string()))
}
