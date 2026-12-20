package com.ainsx.todoassistant;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@CapacitorPlugin(name = "LocalLlm")
public class LocalLlmPlugin extends Plugin {

    static {
        System.loadLibrary("localllm");
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private native boolean nativeLoadModel(String path, int nCtx);
    private native String nativeGenerate(String prompt, int maxTokens);
    private native void nativeUnload();
    private native boolean nativeIsLoaded();

    @PluginMethod
    public void loadModel(PluginCall call) {
        String path = call.getString("path");
        int nCtx = call.getInt("contextSize", 1024);
        if (path == null) {
            call.reject("path is required");
            return;
        }
        final String finalPath = path;
        executor.execute(() -> {
            boolean ok = nativeLoadModel(finalPath, nCtx);
            JSObject ret = new JSObject();
            ret.put("loaded", ok);
            if (ok) {
                call.resolve(ret);
            } else {
                call.reject("Failed to load model from " + finalPath);
            }
        });
    }

    @PluginMethod
    public void generate(PluginCall call) {
        String prompt = call.getString("prompt");
        int maxTokens = call.getInt("maxTokens", 200);
        if (prompt == null) {
            call.reject("prompt is required");
            return;
        }
        final String finalPrompt = prompt;
        executor.execute(() -> {
            try {
                String text = nativeGenerate(finalPrompt, maxTokens);
                JSObject ret = new JSObject();
                ret.put("text", text);
                call.resolve(ret);
            } catch (Throwable t) {
                call.reject("Local generation failed: " + t.getMessage());
            }
        });
    }

    @PluginMethod
    public void isLoaded(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("loaded", nativeIsLoaded());
        call.resolve(ret);
    }

    @PluginMethod
    public void unload(PluginCall call) {
        executor.execute(() -> {
            nativeUnload();
            call.resolve();
        });
    }
}
