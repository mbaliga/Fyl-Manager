#pragma once

#include <QVariantMap>

// The Rust core as Qt types: a request map in, an answer map with "ok" or "error" out.
// See core/crates/fylz-ffi-c/src/lib.rs for the requests.
namespace core {

// Blocks for as long as the disk does. Not for the UI thread, except for single small steps.
QVariantMap call(const QVariantMap &request);

quint64 start(const QVariantMap &request);
QVariantMap poll(quint64 job);
void cancel(quint64 job);

// Tells the core how to reach the system trash where it has none of its own.
void installTrash();

} // namespace core
