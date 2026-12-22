//! Scans a music library with the same code as the app, and lists anything suspicious.

use std::collections::BTreeMap;
use std::io::{self, IsTerminal, Write};
use std::path::{Path, PathBuf};
use std::process::ExitCode;

use clap::Parser;
use obelus_core::library::{self, Track};

/// Reads a music library, without changing it, and lists anything suspicious.
#[derive(Parser)]
struct Args {
    /// The folder that contains the artist folders
    library: PathBuf,
    /// Also list every album as the app would show it
    #[arg(long)]
    albums: bool,
}

fn main() -> ExitCode {
    let args = Args::parse();
    match run(&args) {
        Err(error) if error.kind() != io::ErrorKind::BrokenPipe => {
            eprintln!("{}: {error}", args.library.display());
            ExitCode::FAILURE
        }
        _ => ExitCode::SUCCESS,
    }
}

fn run(args: &Args) -> io::Result<()> {
    let show_progress = io::stderr().is_terminal();
    let library = library::scan(&args.library, |done, total| {
        if show_progress && (done.is_multiple_of(5) || done == total) {
            eprint!(
                "\r{done}/{total} albums{}",
                if done == total { "\n" } else { "" }
            );
        }
    })?;

    // Not println!, which panics when the output is piped into `head`.
    let mut out = io::BufWriter::new(io::stdout().lock());
    report(&mut out, args, &library)?;
    out.flush()
}

fn report(out: &mut impl Write, args: &Args, library: &library::Library) -> io::Result<()> {
    let relative = |path: &Path| match path.strip_prefix(&args.library) {
        Ok(path) if !path.as_os_str().is_empty() => path.display().to_string(),
        _ => path.display().to_string(),
    };

    let mut albums = BTreeMap::<_, Vec<&Track>>::new();
    for track in &library.tracks {
        let key = (
            track.album_artist.names.join("; "),
            track.date.get(..4).unwrap_or(&track.date),
            &track.album,
        );
        albums.entry(key).or_default().push(track);
    }
    if args.albums {
        let mut current = None;
        for ((artist, year, album), tracks) in &albums {
            if current != Some(artist) {
                writeln!(out, "{artist}")?;
                current = Some(artist);
            }
            writeln!(out, "    {year}  {album} ({} tracks)", tracks.len())?;
        }
        writeln!(out)?;
    }

    // Kind of problem -> description -> where. The same problem on several songs of an album is
    // listed once.
    let mut kinds = BTreeMap::<_, BTreeMap<_, BTreeMap<PathBuf, Vec<&Path>>>>::new();
    for issue in &library.issues {
        let folder = match issue.path.parent() {
            Some(parent) if issue.path != args.library => parent.to_owned(),
            _ => PathBuf::new(),
        };
        kinds
            .entry(issue.problem.heading())
            .or_default()
            .entry(issue.problem.to_string())
            .or_default()
            .entry(folder)
            .or_default()
            .push(&issue.path);
    }
    for ((_, heading), problems) in &kinds {
        let count: usize = problems
            .values()
            .flat_map(BTreeMap::values)
            .map(Vec::len)
            .sum();
        writeln!(out, "{heading} ({count})")?;
        for (problem, folders) in problems {
            if !problem.is_empty() {
                writeln!(out, "    {problem}")?;
            }
            for (folder, paths) in folders {
                match paths[..] {
                    [path] => writeln!(out, "        {}", relative(path))?,
                    _ => writeln!(out, "        {}/ ({} files)", relative(folder), paths.len())?,
                }
            }
        }
        writeln!(out)?;
    }

    let mut formats = BTreeMap::<_, usize>::new();
    for track in &library.tracks {
        *formats.entry(track.format).or_default() += 1;
    }
    let formats: Vec<_> = formats
        .iter()
        .map(|(format, n)| format!("{n} {format:?}"))
        .collect();
    writeln!(
        out,
        "{} tracks ({}) on {} albums",
        library.tracks.len(),
        formats.join(", "),
        albums.len()
    )?;
    writeln!(out, "{} things to look at", library.issues.len())
}
