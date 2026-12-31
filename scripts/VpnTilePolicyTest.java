package com.altvos;

public final class VpnTilePolicyTest {
    public static void main(String[] args) {
        String k=VpnTilePolicy.KEY;
        VpnTilePolicy.Change free=VpnTilePolicy.toggle(false,"com.a\n!com.hidden\ncom.b","com.b\ncom.a");
        assert free.enabled;
        assert free.order.equals("com.a\n!com.hidden\ncom.b\n"+k);
        assert free.favorites.equals("com.b\ncom.a\n"+k);
        assert VpnTilePolicy.label(true,free.order,free.favorites).equals("В Dock");
        VpnTilePolicy.Change full=VpnTilePolicy.toggle(false,
            "com.a\ncom.b\ncom.c\ncom.d\ncom.e\ncom.f",
            "com.a\ncom.b\ncom.c\ncom.d\ncom.e\ncom.f");
        assert full.favorites.equals("com.a\ncom.b\ncom.c\ncom.d\ncom.e\ncom.f");
        assert full.order.endsWith("\n"+k);
        assert VpnTilePolicy.label(true,full.order,full.favorites).equals("В каталоге");
        assert VpnTilePolicy.label(true,"!"+k,"").equals("Скрыта");
        assert VpnTilePolicy.label(false,k,k).equals("Выкл.");
        VpnTilePolicy.Change disabled=VpnTilePolicy.toggle(true,
            "com.a\n!"+k+"\n!com.hidden\ncom.b","com.a\n"+k);
        assert !disabled.enabled && disabled.order.equals("com.a\n!com.hidden\ncom.b");
        assert disabled.favorites.equals("com.a");
        VpnTilePolicy.Change restored=VpnTilePolicy.toggle(false,"com.a\n!"+k,"com.a");
        assert restored.order.equals("com.a\n"+k) && restored.favorites.equals("com.a\n"+k);
        VpnTilePolicy.Change legacy=VpnTilePolicy.toggle(false,"","-");
        assert legacy.order.equals(k)&&legacy.favorites.equals("-");
        VpnTilePolicy.Change empty=VpnTilePolicy.toggle(false,"","");
        assert empty.favorites.equals(k);
        // One canonical wording for all consumer surfaces, including old
        // "Не виден"/"Не обнаружен" fallbacks (neither is emitted).
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.ACTIVE,false).equals("Активен");
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.ACTIVE,true).equals("Активен");
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.ABSENT,true).equals("Не активен");
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.ABSENT,false).equals("Не настроен");
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.UNKNOWN,true).equals("Неизвестно");
        assert VpnTilePolicy.status(VpnTilePolicy.Observation.UNKNOWN,false).equals("Неизвестно");
        assert VpnTilePolicy.configuredRoute("@android",false,false,false);
        assert VpnTilePolicy.configuredRoute("",false,true,false);
        assert VpnTilePolicy.configuredRoute("",false,false,true);
        assert !VpnTilePolicy.configuredRoute("",false,true,true);
        assert !VpnTilePolicy.configuredRoute("",false,false,false);
        assert VpnTilePolicy.configuredRoute("selected",true,false,false);
        assert !VpnTilePolicy.configuredRoute("missing",false,true,false);
        assert VpnTilePolicy.switching(VpnTilePolicy.Observation.ACTIVE,VpnTilePolicy.Observation.ACTIVE,100,200);
        assert !VpnTilePolicy.switching(VpnTilePolicy.Observation.ABSENT,VpnTilePolicy.Observation.ACTIVE,100,200);
        assert !VpnTilePolicy.switching(VpnTilePolicy.Observation.ACTIVE,VpnTilePolicy.Observation.ACTIVE,200,200);
        assert VpnTilePolicy.SWITCHING.equals("Переключение…");
        System.out.println("VPN tile and canonical network observation / routing / toggle policy passed");
    }
}
