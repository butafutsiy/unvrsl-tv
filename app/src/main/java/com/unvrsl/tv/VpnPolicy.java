package com.unvrsl.tv;

/** Allowlisted external client integrations; no arbitrary commands or shell access. */
final class VpnPolicy {
    static final String WG="com.wireguard.android", OVPN="de.blinkt.openvpn", CONNECT="net.openvpn.openvpn";
    static final String WG_PERMISSION=WG+".permission.CONTROL_TUNNELS";
    static final String[] PACKAGES={"com.happproxy","su.happ.proxyutility","com.v2ray.ang","com.v2ray.ang.fdroid","com.v2raytun.android","dev.hexasoftware.v2box",WG,OVPN,CONNECT,"app.hiddify.com","org.amnezia.vpn","moe.nb4a","com.nebula.karing","com.clashforandroid","com.github.kr328.clash","com.surfshark.vpnclient.android","com.nordvpn.android","com.protonvpn.android","com.expressvpn.vpn"};
    static final String[] LABELS={"Happ (Play)","Happ (GitHub)","v2rayNG","v2rayNG (F-Droid)","v2rayTun","V2Box","WireGuard","OpenVPN for Android","OpenVPN Connect","Hiddify","AmneziaVPN","NekoBox","Karing","Clash","Clash for Android","Surfshark","NordVPN","Proton VPN","ExpressVPN"};
    static String action(String pkg){for(int i=0;i<6;i++)if(PACKAGES[i].equals(pkg))return pkg+".action.widget.click";return null;}
    static boolean requiresProfile(String pkg){return WG.equals(pkg)||OVPN.equals(pkg)||CONNECT.equals(pkg);}
    static boolean direct(String pkg){return action(pkg)!=null||requiresProfile(pkg);}
    static boolean validProfile(String p){return p!=null&&!p.trim().isEmpty()&&p.length()<=256&&p.chars().noneMatch(Character::isISOControl);}
    static String profileKey(String pkg){return "vpnProfile:"+pkg;}
    static String command(String pkg,boolean active){if(WG.equals(pkg))return WG+".action.SET_TUNNEL_"+(active?"DOWN":"UP");if(CONNECT.equals(pkg))return CONNECT+(active?".DISCONNECT":".CONNECT");if(OVPN.equals(pkg))return OVPN+".api."+(active?"DisconnectVPN":"ConnectVPN");return action(pkg);}
    static String label(String pkg){for(int i=0;i<PACKAGES.length;i++)if(PACKAGES[i].equals(pkg))return LABELS[i];return pkg;}
    static boolean reached(boolean before,boolean now){return before!=now;}
}
