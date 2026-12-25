use super::*;

/// A file of one-second words `Wa`, `Wb`, … with half a second of silence
/// after each, every fifth word ending a sentence.
fn file(audio_idx: usize, n: usize) -> RefFile {
    RefFile {
        audio_idx,
        file: format!("{audio_idx:02}.mp3"),
        words: (0..n)
            .map(|k| RefEntry {
                w: format!(" W{}{}", letters(k), if k % 5 == 4 { "." } else { "" }),
                s: 1.5 * k as f64,
                e: 1.5 * k as f64 + 1.0,
            })
            .collect(),
    }
}

/// `k` spelled in letters, so every word is a spoken word.
fn letters(k: usize) -> String {
    k.to_string()
        .bytes()
        .map(|d| char::from(d - b'0' + b'a'))
        .collect()
}

fn plan(cuts: &[(usize, Option<[usize; 2]>)]) -> Plan {
    Plan {
        cuts: cuts
            .iter()
            .map(|&(file, words)| Cut { file, words })
            .collect(),
    }
}

#[test]
fn abridge_cuts_at_silences_and_shifts_later_words() {
    let (out, lines) = abridge(&plan(&[(0, Some([4, 10]))]), &[file(0, 30)]).expect("abridges");
    // Word 3 ends at 5.5 s and word 4 starts at 6.0; word 9 ends at 14.5 and 10 starts at 15.0.
    assert_eq!(out.files[0].keep, [(0.0, Some(5.75)), (14.75, None)]);
    assert_eq!(
        out.files[0].filter,
        "[0:a]asplit=2[s0][s1];[s0]atrim=start=0.000:end=5.750,asetpts=PTS-STARTPTS[k0];\
         [s1]atrim=start=14.750,asetpts=PTS-STARTPTS[k1];[k0][k1]concat=n=2:v=0:a=1[out]"
    );
    let words = &lines[0].words;
    assert_eq!(words.len(), 24);
    assert_eq!((words[4].w.as_str(), words[4].s), (" Wba", 15.0 - 9.0));
    assert_eq!(out.kept_share, 24.0 / 30.0);
    // From word 10 to the first sentence end three words on, word 14.
    assert_eq!(
        out.after_cuts,
        [Mark {
            audio_idx: 0,
            start: 6.0,
            end: 1.5 * 14.0 - 9.0
        }]
    );
}

#[test]
fn abridge_drops_a_whole_file_and_marks_the_next_one() {
    let reference = [file(0, 10), file(1, 10), file(2, 10)];
    let (out, lines) = abridge(&plan(&[(1, None)]), &reference).expect("abridges");
    let names: Vec<(usize, &str)> = lines
        .iter()
        .map(|l| (l.audio_idx, l.file.as_str()))
        .collect();
    assert_eq!(names, [(0, "abridged_00.mp3"), (1, "abridged_02.mp3")]);
    assert_eq!(out.files[1].keep, [(0.0, None)]);
    assert_eq!(out.kept_share, 20.0 / 30.0);
    assert_eq!(out.after_cuts.len(), 1);
    assert_eq!(
        (out.after_cuts[0].audio_idx, out.after_cuts[0].start),
        (1, 0.0)
    );
}

#[test]
fn abridge_rejects_a_cut_with_no_silence_around_it() {
    let mut f = file(0, 30);
    f.words[3].e = f.words[4].s - 0.1;
    let err = abridge(&plan(&[(0, Some([4, 10]))]), &[f]).expect_err("a word would be split");
    assert!(
        err.to_string().contains("no silence before word 4"),
        "{err}"
    );
}
