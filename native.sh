# adds Wham's own recorder to the Android app (run from the app folder)
set -e
D=android/app/src/main/java/io/github/thefantablu/wham
cp ../WhamMicPlugin.java "$D/"
cat > "$D/MainActivity.java" <<'JAVA'
package io.github.thefantablu.wham;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(WhamMicPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
JAVA
