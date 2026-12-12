package com.unvrsl.tv;

public final class VpnPolicyTest {
    private static int n;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;System.out.println("PASS: VPN "+label);}
    public static void main(String[] args){
        check(VpnPolicy.PACKAGES.length==VpnPolicy.LABELS.length,"client labels");
        check(new java.util.HashSet<>(java.util.Arrays.asList(VpnPolicy.PACKAGES)).size()==VpnPolicy.PACKAGES.length,"unique clients");
        check("com.v2ray.ang.action.widget.click".equals(VpnPolicy.command("com.v2ray.ang",false)),"v2rayNG command");
        check("com.happproxy.action.widget.click".equals(VpnPolicy.command("com.happproxy",true)),"Happ command");
        check("com.wireguard.android.action.SET_TUNNEL_UP".equals(VpnPolicy.command(VpnPolicy.WG,false)),"WireGuard up");
        check("com.wireguard.android.action.SET_TUNNEL_DOWN".equals(VpnPolicy.command(VpnPolicy.WG,true)),"WireGuard down");
        check("de.blinkt.openvpn.api.ConnectVPN".equals(VpnPolicy.command(VpnPolicy.OVPN,false)),"OpenVPN Android connect");
        check("de.blinkt.openvpn.api.DisconnectVPN".equals(VpnPolicy.command(VpnPolicy.OVPN,true)),"OpenVPN Android disconnect");
        check("net.openvpn.openvpn.CONNECT".equals(VpnPolicy.command(VpnPolicy.CONNECT,false)),"Connect connect");
        check("net.openvpn.openvpn.DISCONNECT".equals(VpnPolicy.command(VpnPolicy.CONNECT,true)),"Connect disconnect");
        check(!VpnPolicy.direct("app.hiddify.com")&&!VpnPolicy.direct("unknown"),"unsupported clients open only");
        check(VpnPolicy.requiresProfile(VpnPolicy.WG)&&VpnPolicy.requiresProfile(VpnPolicy.OVPN)&&VpnPolicy.requiresProfile(VpnPolicy.CONNECT),"profile required");
        check(VpnPolicy.validProfile("Home-01")&&!VpnPolicy.validProfile(" ")&&!VpnPolicy.validProfile("a\nb")&&!VpnPolicy.validProfile("x".repeat(257)),"profile validation");
        check(!VpnPolicy.reached(false,false)&&!VpnPolicy.reached(true,true)&&VpnPolicy.reached(false,true)&&VpnPolicy.reached(true,false),"status must change");
        System.out.println("VPN policy: "+n+" passed");
    }
}
