use jni::EnvUnowned;
use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JClass, JString};
use unicode_normalization::UnicodeNormalization;
use unicode_normalization::char::is_combining_mark;

pub fn normalize(value: &str) -> String {
    value
        .nfd()
        .filter(|character| !is_combining_mark(*character))
        .flat_map(|character| character.to_lowercase())
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

pub fn build_title(transcript: &str) -> String {
    let cleaned = transcript.split_whitespace().collect::<Vec<_>>().join(" ");
    let truncated = cleaned.chars().take(56).collect::<String>();
    let mut characters = truncated.chars();
    match characters.next() {
        Some(first) if !first.is_whitespace() => {
            first.to_uppercase().collect::<String>() + characters.as_str()
        }
        _ => "Note sans titre".to_string(),
    }
}

pub fn search_score(query: &str, candidate: &str) -> f64 {
    let query = normalize(query);
    let candidate = normalize(candidate);
    if query.is_empty() || candidate.is_empty() {
        return 0.0;
    }

    let terms = query.split_whitespace().collect::<Vec<_>>();
    if terms.iter().any(|term| !candidate.contains(term)) {
        return 0.0;
    }

    let mut score = terms.len() as f64 * 10.0;
    if candidate.contains(&query) {
        score += 100.0;
    }
    if terms.len() > 1 {
        score += 20.0;
    }
    if candidate
        .split_whitespace()
        .any(|word| terms.iter().any(|term| word.starts_with(term)))
    {
        score += 5.0;
    }
    score
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_fr_minot_core_MinotCore_nativeNormalize<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    input: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<_> {
            let input: String = input.to_string();
            JString::from_str(env, normalize(&input))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_fr_minot_core_MinotCore_nativeBuildTitle<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    input: JString<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<_> {
            let input: String = input.to_string();
            JString::from_str(env, build_title(&input))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_fr_minot_core_MinotCore_nativeSearchScore<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    query: JString<'caller>,
    candidate: JString<'caller>,
) -> f64 {
    unowned_env
        .with_env(|_env| -> jni::errors::Result<_> {
            let query: String = query.to_string();
            let candidate: String = candidate.to_string();
            Ok(search_score(&query, &candidate))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_fr_minot_core_MinotCore_nativeVersion<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> jni::errors::Result<_> {
            JString::from_str(env, env!("CARGO_PKG_VERSION"))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[cfg(test)]
mod tests {
    use super::{build_title, normalize, search_score};

    #[test]
    fn normalize_removes_accents_and_extra_whitespace() {
        assert_eq!(normalize("  Élève   À PARIS "), "eleve a paris");
        assert_eq!(normalize("Crème brûlée"), "creme brulee");
    }

    #[test]
    fn title_is_capitalized_and_bounded() {
        assert_eq!(
            build_title("  bonjour   tout le monde  "),
            "Bonjour tout le monde"
        );
        assert_eq!(build_title("   "), "Note sans titre");
        assert!(build_title(&"é".repeat(100)).chars().count() <= 56);
    }

    #[test]
    fn score_requires_all_terms_and_rewards_phrases() {
        let candidate = "Préparer la réunion de demain";
        assert!(search_score("reunion demain", candidate) > 0.0);
        assert!(search_score("réunion de demain", candidate) > 100.0);
        assert!(search_score("réunion", candidate) > 0.0);
        assert_eq!(search_score("réunion absente", candidate), 0.0);
        assert_eq!(search_score("", candidate), 0.0);
    }
}
