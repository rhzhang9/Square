package dev.lelonio.square.scripting;

import android.os.SharedMemory;

// Inputs may exceed Binder's transaction limit. Results are bounded strings.
interface IScriptRuntime {
    String evaluate(in SharedMemory source);
}
