//! Brave handles network decisions. WebView keeps ownership of navigation and cookies.
//! Only app-provided, inert replacement resources can reach a WebResourceResponse.
use adblock::{
    Engine, FilterSet,
    lists::{ParseOptions, ParsedLine, RuleTypes, parse_filter},
    request::Request,
    resources::{MimeType, Resource, ResourceType},
};
use sha2::{Digest, Sha256};
use std::{
    collections::{HashSet, hash_map::DefaultHasher},
    fs,
    hash::{Hash, Hasher},
    path::Path,
    sync::Arc,
};

fn options() -> ParseOptions {
    ParseOptions {
        rule_types: RuleTypes::NetworkOnly,
        ..ParseOptions::default()
    }
}

// One FFI call per list, not per rule. Don't claim credit for modifiers that
// WebView cannot apply, or convert them into ordinary blocking rules.
#[uniffi::export]
pub fn brave_network_rules(text: String) -> String {
    let mut kept = String::with_capacity(text.len());
    for line in text.lines() {
        let Ok(ParsedLine::Network(f)) = parse_filter(line, false, options()) else {
            continue;
        };
        if f.is_removeparam() || f.is_csp() || f.is_generic_hide() {
            continue;
        }
        kept.push_str(line);
        kept.push('\n');
    }
    kept
}

fn resource(name: &str, aliases: &[&str], mime: MimeType, encoded: &str) -> Resource {
    Resource {
        name: name.to_owned(),
        aliases: aliases.iter().map(|s| (*s).to_owned()).collect(),
        kind: ResourceType::Mime(mime),
        content: encoded.to_owned(),
        dependencies: vec![],
        permission: Default::default(),
    }
}

fn build(rules: String, cache: &Path, slot: usize) -> Engine {
    // Cache only data generated locally, never downloaded binary engine images.
    // One file per category bounds disk usage across list updates.
    let digest = Sha256::digest(rules.as_bytes());
    let path = cache.join(format!("brave-014-v1-{slot}.bin"));
    let mut engine = Engine::default();
    let cached = !cache.as_os_str().is_empty()
        && fs::metadata(&path).is_ok_and(|m| m.len() <= 64 * 1024 * 1024)
        && fs::read(&path).is_ok_and(|bytes| {
            bytes
                .strip_prefix(&digest[..])
                .is_some_and(|data| engine.deserialize(data).is_ok())
        });
    if !cached {
        let mut set = FilterSet::new(false);
        set.add_filter_list(rules, options());
        engine = Engine::new_with_filter_set(set);
        if !cache.as_os_str().is_empty() && fs::create_dir_all(cache).is_ok() {
            use std::io::Write;
            let tmp = path.with_extension("tmp");
            let written = fs::File::create(&tmp).and_then(|mut file| {
                file.write_all(&digest)?;
                file.write_all(&engine.serialize())
            });
            if written.is_ok() {
                let _ = fs::rename(tmp, &path);
            }
        }
    }
    engine.use_resources([
        resource(
            "noop.js",
            &["noopjs"],
            MimeType::ApplicationJavascript,
            "Ow==",
        ),
        resource("noop.css", &["noopcss"], MimeType::TextCss, ""),
        resource("empty", &["noop.txt"], MimeType::TextPlain, ""),
        resource(
            "1x1.gif",
            &["1x1-transparent.gif"],
            MimeType::ImageGif,
            "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7",
        ),
    ]);
    engine
}

// Brave excludes popups from untyped filters. Preserve Ventus's narrower
// whole-ad-host policy without duplicating thousands of rules in the engine.
#[derive(Default)]
struct PopupHosts {
    deny: Vec<u64>,
    allow: Vec<u64>,
}

fn host_key(host: &str) -> u64 {
    let mut h = DefaultHasher::new();
    host.hash(&mut h);
    h.finish()
}

impl PopupHosts {
    fn new(text: &str, disabled: &HashSet<&str>, trackers: bool) -> Self {
        let mut hosts = Self::default();
        for line in text.lines() {
            let exception = line.starts_with("@@");
            if (trackers && !exception) || disabled.contains(line) {
                continue;
            }
            let Some(host) = line
                .strip_prefix("@@")
                .unwrap_or(line)
                .strip_prefix("||")
                .and_then(|s| s.strip_suffix('^'))
            else {
                continue;
            };
            if host.contains('.')
                && host
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'-')
            {
                let keys = if exception {
                    &mut hosts.allow
                } else {
                    &mut hosts.deny
                };
                keys.push(host_key(&host.to_ascii_lowercase()));
            }
        }
        hosts.deny.sort_unstable();
        hosts.allow.sort_unstable();
        hosts
    }

    fn matches(&self, mut host: &str) -> (bool, bool) {
        let mut hit = false;
        loop {
            let key = host_key(host);
            if self.allow.binary_search(&key).is_ok() {
                return (false, true);
            }
            hit |= self.deny.binary_search(&key).is_ok();
            let Some((_, parent)) = host.split_once('.') else {
                return (hit, false);
            };
            host = parent;
        }
    }
}

#[derive(uniffi::Object)]
pub struct BraveNetwork {
    // Ads, trackers, cookie notices and My Filters are disjoint partitions.
    // Toggling protection must not synchronously rebuild the engine.
    partitions: Vec<(i32, Engine, PopupHosts)>,
}

#[uniffi::export]
impl BraveNetwork {
    #[uniffi::constructor]
    pub fn new(
        ads: String,
        trackers: String,
        cookies: String,
        mine: String,
        cache_dir: String,
    ) -> Arc<Self> {
        let groups = [ads, trackers, cookies, mine];
        let mut disabled = String::new();
        for line in groups
            .iter()
            .flat_map(|text| text.lines())
            .filter(|s| s.contains("badfilter"))
        {
            if let Ok(ParsedLine::Network(f)) = parse_filter(line, false, options())
                && f.is_badfilter()
            {
                disabled.push_str(line);
                disabled.push('\n');
            }
        }
        let disabled_hosts = disabled
            .lines()
            .filter_map(|s| s.strip_suffix("$badfilter"))
            .collect();
        let mut partitions = Vec::new();
        for (slot, mut rules) in groups.into_iter().enumerate() {
            if rules.is_empty() {
                continue;
            }
            let popups = PopupHosts::new(&rules, &disabled_hosts, slot == 1);
            rules.push('\n');
            rules.push_str(&disabled);
            partitions.push((1 << slot, build(rules, Path::new(&cache_dir), slot), popups));
        }
        Arc::new(Self { partitions })
    }

    // Primitive return avoids allocating a result object across the bridge.
    // Values correspond to NetworkAction in the Android engine.
    pub fn decide(&self, url: &str, page: &str, kind: &str, method: &str, mask: i32) -> i32 {
        let Ok(request) = Request::new(url, page, kind, method) else {
            return 0;
        };
        let mut blocked = false;
        let mut excepted = false;
        let mut replacement = None;
        for (bit, engine, popups) in &self.partitions {
            if mask & bit == 0 {
                continue;
            }
            // Personal filters may override list exceptions, but personal
            // exceptions also unblock subscriptions. Important rules win.
            let result = engine.check_network_request_subset(&request, false, true);
            replacement = result.redirect.or(replacement);
            if result.important {
                return action(replacement.as_deref());
            }
            let (deny, allow) = if kind == "popup" {
                popups.matches(&request.hostname)
            } else {
                (false, false)
            };
            if *bit == 8 {
                if allow || result.exception.is_some() {
                    return 0;
                }
                if deny || result.filter.is_some() {
                    return action(replacement.as_deref());
                }
            } else {
                blocked |= deny || result.filter.is_some();
                excepted |= allow || result.exception.is_some();
            }
        }
        if blocked && !excepted {
            action(replacement.as_deref())
        } else {
            0
        }
    }
}

fn action(redirect: Option<&str>) -> i32 {
    match redirect
        .and_then(|s| s.split_once(';'))
        .map(|(mime, _)| mime)
    {
        Some("data:application/javascript") => 2,
        Some("data:text/css") => 3,
        Some("data:text/plain") => 4,
        Some("data:image/gif") => 5,
        _ => 1,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unsupported_modifiers_never_become_plain_blocks() {
        let rules = brave_network_rules(
            "||site.test^$removeparam=utm_source\n||site.test^$csp=script-src 'none'\n||site.test^$unknown-option\n||ads.test^\nsite.test##.ad".into(),
        );
        assert_eq!(rules, "||ads.test^\n");
    }

    #[test]
    fn masks_and_popup_policy() {
        let engine = BraveNetwork::new(
            "||ads.test^\n||skip.test^\n||sale.test^$popup".into(),
            "||track.test^\n||skip.test^$badfilter".into(),
            String::new(),
            "@@||ok.ads.test^".into(),
            String::new(),
        );
        let check = |host: &str, kind, mask| {
            engine.decide(
                &format!("https://{host}/"),
                "https://news.test/",
                kind,
                "GET",
                mask,
            )
        };
        assert_eq!(check("ads.test", "script", 1), 1);
        assert_eq!(check("ads.test", "script", 2), 0);
        assert_eq!(check("a.ads.test", "popup", 15), 1);
        assert_eq!(check("ok.ads.test", "popup", 15), 0);
        assert_eq!(check("track.test", "popup", 15), 0);
        assert_eq!(check("sale.test", "popup", 15), 1);
        assert_eq!(check("sale.test", "script", 15), 0);
        assert_eq!(check("skip.test", "popup", 15), 0);
        assert_eq!(check("skip.test", "script", 15), 0);
    }
}
