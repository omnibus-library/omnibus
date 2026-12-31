//! The `omnisync` binary: hands its arguments to `cli::main_with` with
//! stdout locked, and exits with the code it returns.

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let stdout = std::io::stdout();
    let code = omnisync::cli::main_with(&args, &mut stdout.lock());
    std::process::exit(code);
}
