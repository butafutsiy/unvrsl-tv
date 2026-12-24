package qa.unvrsl.stockfixture;
public class Fixture extends android.app.Activity {
 @Override public void onCreate(android.os.Bundle b) {super.onCreate(b); android.widget.TextView t=new android.widget.TextView(this); t.setText("Disposable stock preflight: native app launched"); t.setTextSize(32); setContentView(t);}
}