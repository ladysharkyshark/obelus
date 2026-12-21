//! The platform-independent part of Obelus, called from Kotlin through UniFFI.

pub mod gain;
pub mod library;

uniffi::setup_scaffolding!();

/// Greets a device by name and says which build of the core is answering.
#[uniffi::export]
pub fn greeting(device: &str) -> String {
    format!(
        "Hello, {device}!\n††† from Rust, obelus-core {} on {}-{}",
        env!("CARGO_PKG_VERSION"),
        std::env::consts::ARCH,
        std::env::consts::OS,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn greeting_keeps_unicode_intact() {
        let text = greeting("†††");
        assert!(text.starts_with("Hello, †††!\n"));
        assert!(text.contains("††† from Rust"));
    }
}
