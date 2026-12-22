//! Finds and undoes text that was decoded with the wrong character encoding before it reached us,
//! either by the program that wrote the tag or because an ID3 frame lies about its encoding.

use std::fs::File;
use std::io::{self, Read};
use std::path::Path;

use chardetng::{EncodingDetector, Iso2022JpDetection, Utf8Detection};
use encoding_rs::{
    Encoding, ISO_8859_2, ISO_8859_4, WINDOWS_1250, WINDOWS_1252, WINDOWS_1254, WINDOWS_1257,
    WINDOWS_1258,
};

#[derive(Debug, PartialEq, Eq)]
pub(super) enum Text {
    Fine,
    /// The damage leaves no real doubt about the original.
    Repaired {
        text: String,
        encoding: &'static str,
    },
    /// Looks damaged, but a person has to decide.
    Suspicious {
        guess: Option<String>,
    },
}

/// Reads a text file in whatever encoding it seems to have, but not more than `limit` bytes.
pub fn read(path: &Path, limit: usize) -> io::Result<String> {
    let mut bytes = Vec::new();
    File::open(path)?
        .take(limit as u64)
        .read_to_end(&mut bytes)?;
    let encoding = if let Some((encoding, _)) = Encoding::for_bom(&bytes) {
        encoding
    } else {
        let mut detector = EncodingDetector::new(Iso2022JpDetection::Deny);
        detector.feed(&bytes, true);
        detector.guess(None, Utf8Detection::Allow)
    };
    Ok(encoding.decode(&bytes).0.into_owned())
}

/// The first `limit` characters.
pub(crate) fn cut(text: &str, limit: usize) -> &str {
    let end = text.char_indices().nth(limit);
    end.map_or(text, |(end, _)| &text[..end])
}

pub(super) fn check(text: &str) -> Text {
    if text.is_ascii() {
        return Text::Fine;
    }
    // C1 control characters never occur in real names. They are what the punctuation of
    // Windows-1252 turns into when it is read as Latin-1.
    let has_c1 = text.chars().any(is_c1);
    let Some(bytes) = original_bytes(text) else {
        return if has_c1 || text.contains(char::REPLACEMENT_CHARACTER) {
            Text::Suspicious { guess: None }
        } else {
            Text::Fine
        };
    };
    let western = WINDOWS_1252.decode_without_bom_handling(&bytes).0;

    if let Ok(utf8) = str::from_utf8(&bytes) {
        if !is_plausible_western(&western, utf8) {
            return Text::Repaired {
                text: utf8.to_owned(),
                encoding: "UTF-8",
            };
        }
        if !has_c1 {
            return Text::Suspicious {
                guess: Some(utf8.to_owned()),
            };
        }
    }

    // Beyond Latin-1, the characters were decoded properly by something.
    if text.chars().any(|c| c > '\u{ff}') {
        return if has_c1 {
            Text::Suspicious { guess: None }
        } else {
            Text::Fine
        };
    }
    let mut detector = EncodingDetector::new(Iso2022JpDetection::Deny);
    detector.feed(&bytes, true);
    let guess = detector.guess(None, Utf8Detection::Deny);

    if has_c1 {
        // The detector knows letters, not names like "†††" that consist of symbols.
        let only_symbols = western
            .chars()
            .all(|c| c.is_ascii() || "†‡•…–—‘’“”™".contains(c));
        if (only_symbols || is_latin(guess)) && !western.chars().any(is_c1) {
            return Text::Repaired {
                text: western.into_owned(),
                encoding: WINDOWS_1252.name(),
            };
        }
    } else if is_latin(guess)
        || !bytes
            .windows(2)
            .any(|pair| !pair[0].is_ascii() && !pair[1].is_ascii())
    {
        return Text::Fine;
    }
    let (guess, _) = guess.decode_without_bom_handling(&bytes);
    Text::Suspicious {
        guess: Some(guess.into_owned()),
    }
}

fn is_c1(c: char) -> bool {
    ('\u{80}'..='\u{9f}').contains(&c)
}

/// The bytes behind text that was read as Latin-1 or Windows-1252, if it can have been.
fn original_bytes(text: &str) -> Option<Vec<u8>> {
    text.chars()
        .map(|c| {
            u8::try_from(c).ok().or_else(|| {
                let mut buffer = [0; 4];
                let (bytes, _, unmappable) = WINDOWS_1252.encode(c.encode_utf8(&mut buffer));
                (!unmappable).then(|| bytes[0])
            })
        })
        .collect()
}

/// "BEYONCÉ’S" in Windows-1252 also happens to be valid UTF-8, for "BEYONCɒS". Believe the UTF-8
/// reading unless each of its characters is a letter followed by ordinary punctuation.
fn is_plausible_western(western: &str, utf8: &str) -> bool {
    // Windows-1252 has one character per byte, so both can be walked in step.
    let mut western = western.chars();
    utf8.chars().all(|c| {
        western.next();
        let rest: String = western.by_ref().take(c.len_utf8() - 1).collect();
        rest.chars().all(|c| "‘’“”…™®»›–—".contains(c))
    })
}

fn is_latin(encoding: &'static Encoding) -> bool {
    [
        WINDOWS_1250,
        WINDOWS_1252,
        WINDOWS_1254,
        WINDOWS_1257,
        WINDOWS_1258,
        ISO_8859_2,
        ISO_8859_4,
    ]
    .contains(&encoding)
}

#[cfg(test)]
mod tests {
    use super::*;
    use encoding_rs::{EUC_KR, SHIFT_JIS, WINDOWS_1251};

    fn latin1(bytes: &[u8]) -> String {
        bytes.iter().copied().map(char::from).collect()
    }

    fn repaired(text: &str, encoding: &'static str) -> Text {
        Text::Repaired {
            text: text.to_owned(),
            encoding,
        }
    }

    #[test]
    fn leaves_good_text_alone() {
        for text in [
            "",
            "Crosses",
            "†††",
            "†",
            "✝✝✝",
            "Björk",
            "Sigur Rós",
            "Ágætis byrjun",
            "Mötley Crüe",
            "Þú",
            "Çok Güzelsin",
            "Dvořák",
            "Où êtes–vous ?",
            "« À la vie »",
            "©®™",
            "東京事変",
            "Кино",
            "방탄소년단",
            "فيروز",
            "עברית",
            "Μίκης",
            "ไทย",
            "🎵",
            "Don’t “Stop” …",
        ] {
            assert_eq!(check(text), Text::Fine, "{text}");
        }
    }

    #[test]
    fn undoes_utf8_read_as_latin1_or_windows_1252() {
        for text in [
            "†††",
            "†his Is a †rick",
            "Beyoncé",
            "東京事変",
            "Кино",
            "Don’t",
            "🎵",
        ] {
            let as_latin1 = latin1(text.as_bytes());
            assert_eq!(check(&as_latin1), repaired(text, "UTF-8"), "{text}");
            let as_1252 = WINDOWS_1252.decode_without_bom_handling(text.as_bytes()).0;
            assert_eq!(check(&as_1252), repaired(text, "UTF-8"), "{text}");
        }
    }

    #[test]
    fn undoes_windows_1252_read_as_latin1() {
        for text in [
            "†††",
            "†his Is a †rick",
            "Don’t",
            "BEYONCÉ’S",
            "“Heroes”",
            "Þú … – live",
        ] {
            let damaged = latin1(&WINDOWS_1252.encode(text).0);
            assert_eq!(check(&damaged), repaired(text, "windows-1252"), "{text}");
        }
    }

    #[test]
    fn only_guesses_at_other_encodings() {
        for (text, encoding) in [
            ("東京事変", SHIFT_JIS),
            ("カタカナ", SHIFT_JIS),
            ("Молчат Дома", WINDOWS_1251),
            ("방탄소년단", EUC_KR),
        ] {
            let damaged = latin1(&encoding.encode(text).0);
            assert_eq!(
                check(&damaged),
                Text::Suspicious {
                    guess: Some(text.to_owned())
                },
                "{text}"
            );
        }
        assert_eq!(check("Bj\u{fffd}rk"), Text::Suspicious { guess: None });
        // Valid in both readings, so neither is taken for granted.
        assert_eq!(
            check("BEYONCÉ’S"),
            Text::Suspicious {
                guess: Some("BEYONCɒS".to_owned())
            }
        );
    }
}
