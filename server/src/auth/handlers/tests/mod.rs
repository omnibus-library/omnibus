//! Tests for the auth register/login/logout/me/account handlers, split by
//! sub-topic into the sibling modules below; the router and JSON request
//! fixtures they share live here.

mod account;
mod book_requests;
mod password;
mod register_login;
mod sessions;
mod status_me;

use axum::{
    body::Body,
    http::{header, Request},
};

use crate::auth::test_support::app;

fn json_req(uri: &str, method: &str, body: serde_json::Value) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .method(method)
        .header("content-type", "application/json")
        .body(Body::from(body.to_string()))
        .unwrap()
}

fn bearer_req(method: &str, uri: &str, token: &str) -> Request<Body> {
    Request::builder()
        .uri(uri)
        .method(method)
        .header(header::AUTHORIZATION, format!("Bearer {token}"))
        .body(Body::empty())
        .unwrap()
}
