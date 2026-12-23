package com.thecreativeshadow.shadowtalk;

import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;
import com.thecreativeshadow.talk.ShadowTalkPlugin;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // The talk engine is a local plugin in com.thecreativeshadow.talk, so it is registered here.
        registerPlugin(ShadowTalkPlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
    }
}
