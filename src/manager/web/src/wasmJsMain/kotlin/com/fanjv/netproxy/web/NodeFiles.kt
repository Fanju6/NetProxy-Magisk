@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.fanjv.netproxy.web

import com.fanjv.netproxy.feature.catalog.data.NODE_FILE_LIMIT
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

@JsFun("""(file, limit, read, fail) => {
    if (file.size > limit) { fail(); return; }
    file.arrayBuffer().then(bytes => read(new TextDecoder('utf-8', {fatal: true}).decode(bytes)))
        .catch(() => fail());
}""")
private external fun readFile(file: JsAny, limit: Int, read: (String) -> Unit, fail: () -> Unit)

internal suspend fun readNodeFile(file: JsAny): String = suspendCancellableCoroutine { continuation ->
    readFile(file, NODE_FILE_LIMIT, { continuation.resume(it) }, { continuation.resumeWithException(IllegalArgumentException()) })
}
