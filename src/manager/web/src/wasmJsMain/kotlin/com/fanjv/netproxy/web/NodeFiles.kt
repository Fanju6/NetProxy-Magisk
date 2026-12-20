@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.web

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@JsFun("""(selected) => {
    const picker = document.createElement('input');
    picker.type = 'file';
    picker.addEventListener('change', () => { if (picker.files.length) selected(picker.files[0]); }, {once: true});
    picker.click();
}""")
internal external fun chooseNodeFile(selected: (JsAny) -> Unit)

@JsFun("""(file, read, fail) => {
    if (file.size > 33554432) { fail('Import file exceeds 32 MiB'); return; }
    file.arrayBuffer().then(bytes => read(new TextDecoder('utf-8', {fatal: true}).decode(bytes)))
        .catch(() => fail('Could not read the selected UTF-8 file'));
}""")
private external fun readFile(file: JsAny, read: (String) -> Unit, fail: (String) -> Unit)

internal suspend fun readNodeFile(file: JsAny): String = suspendCancellableCoroutine { continuation ->
    readFile(file, { continuation.resume(it) }, { continuation.resumeWithException(IllegalArgumentException(it)) })
}
