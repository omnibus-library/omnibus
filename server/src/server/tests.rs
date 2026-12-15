//! Tests for the router's limiter wiring: the auth limiter
//! `build_router_limiters` hands `build_router` follows the rate-limit switch
//! and covers the credential-checking account delete route.

use std::net::IpAddr;

use super::*;

fn loopback() -> IpAddr {
    "127.0.0.1".parse().unwrap()
}

#[tokio::test]
async fn build_router_limiters_auth_admits_every_call_when_rate_limits_are_disabled() {
    let limiters = build_router_limiters(rate_limit::RateLimits::Disabled);
    for _ in 0..=rate_limit::MAX_REQUESTS {
        assert!(limiters.auth.allow(loopback()).await);
    }
}

#[tokio::test]
async fn build_router_limiters_auth_blocks_after_max_when_rate_limits_are_enforced() {
    let limiters = build_router_limiters(rate_limit::RateLimits::Enforced);
    for _ in 0..rate_limit::MAX_REQUESTS {
        assert!(limiters.auth.allow(loopback()).await);
    }
    assert!(!limiters.auth.allow(loopback()).await);
}

#[test]
fn build_router_limiters_auth_prefixes_cover_the_account_delete_route() {
    let limiters = build_router_limiters(rate_limit::RateLimits::Enforced);

    assert!(limiters.auth_prefixes.contains(&"/api/auth/account"));
}
