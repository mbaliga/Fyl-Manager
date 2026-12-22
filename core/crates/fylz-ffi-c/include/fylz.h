/* The Fylz core, as the Qt shell and the iOS app see it.
 *
 * Requests and answers are UTF-8 JSON. A request is an object with an "op"; an answer is
 * {"ok": ...} or {"error": {"code", "path", "detail"}}. src/lib.rs documents every op.
 *
 * Every function may be called from any thread. fylz_call blocks for as long as the disk does, so
 * it belongs on a worker thread. Long work goes through fylz_start, which returns at once. */
#ifndef FYLZ_H
#define FYLZ_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Runs one short operation. The answer is never NULL and must be given to fylz_free. */
char *fylz_call(const char *request);

/* Starts a long operation on its own thread and returns its number, never 0. */
uint64_t fylz_start(const char *request);

/* {"ok": {"done": bool, "progress": {...}, "found": [...], "result": {...}}}. After an answer with
 * "done": true the number is forgotten. */
char *fylz_poll(uint64_t job);

/* Asks a job to stop. It still ends with an answer from fylz_poll. */
void fylz_cancel(uint64_t job);

void fylz_free(char *answer);

/* Moves one path to the system trash and returns 0, or writes a reason into `message` (at most
 * `capacity` bytes with its NUL) and returns anything else. Required on Windows and macOS before
 * anything is trashed; Linux and Ubuntu Touch have the trash built in. May be called from any
 * thread. */
typedef int32_t (*fylz_trash_hook)(const char *path, char *message, size_t capacity);
void fylz_set_trash_hook(fylz_trash_hook hook);

#ifdef __cplusplus
}
#endif

#endif
