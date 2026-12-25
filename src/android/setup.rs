use super::*;

// Order matches SetupFlow.java. The icon indices reuse the control center symbols.
const PAGES: [(&str, &str, &str, i32); 12] = [
    ("", "", "", -1),
    (
        "Настройка UNVRSL TV",
        "Выбирайте действия стрелками на пульте и нажимайте OK. Кнопка «Назад» отложит настройку.",
        "Продолжить",
        -1,
    ),
    (
        "Сети Wi-Fi",
        "Чтобы показать имя сети и найти сети поблизости, Android требует доступ к точному местоположению.",
        "Разрешить",
        4,
    ),
    (
        "Bluetooth",
        "Разрешите доступ к устройствам поблизости, чтобы видеть подключённые пульты, наушники и геймпады.",
        "Разрешить",
        14,
    ),
    (
        "Рекомендации",
        "Доступ к телепрограмме позволит показывать на главном экране подборки, которыми делятся приложения Android TV.",
        "Разрешить",
        15,
    ),
    (
        "Фото профиля",
        "Чтобы поставить ваше фото вместо аватара, нужен доступ к контактам. UNVRSL TV читает только фото профиля «Я» на этом устройстве.",
        "Использовать фото",
        2,
    ),
    (
        "Таймер экрана",
        "Разрешите UNVRSL TV изменять системные настройки, чтобы задавать время отключения экрана прямо из центра управления.",
        "Открыть настройки",
        1,
    ),
    (
        "Не беспокоить",
        "Разрешите UNVRSL TV управлять режимом «Не беспокоить», чтобы включать тишину из центра управления.",
        "Открыть настройки",
        5,
    ),
    (
        "Меню питания",
        "В специальных возможностях включите «UNVRSL TV · Меню питания». Служба открывает меню выключения и не читает содержимое экрана.",
        "Открыть настройки",
        3,
    ),
    (
        "Обновления UNVRSL TV",
        "Разрешите установку приложений из этого источника для обновлений UNVRSL TV. Каждую установку нужно подтвердить в Android.",
        "Открыть настройки",
        16,
    ),
    (
        "Домашний экран",
        "Сделать UNVRSL TV домашним экраном по умолчанию? Тогда кнопка Home на пульте будет открывать UNVRSL TV.",
        "Выбрать UNVRSL TV",
        0,
    ),
    ("", "", "", -1),
];

impl State {
    pub(super) fn setup(&mut self, ui: &Launcher, command: i32) {
        let status = self
            .android
            .call(|env, a| {
                env.call_method(a, "setupAction", "(I)I", &[JValue::Int(command)])?
                    .i()
            })
            .unwrap_or(-1);
        ui.set_setup_waiting(status == -2);
        if status == -2 {
            return;
        }
        let index = status % 100;
        let Some(&(title, body, button, icon)) = PAGES.get(index as usize) else {
            if ui.get_setup_page() >= 0 {
                ui.set_setup_page(-1);
                self.android.avatar(ui);
                self.android.refresh_dashboard(ui);
                self.sync_focus_inner(ui, true);
            }
            return;
        };
        let declined = status >= 100;
        ui.set_setup_title(title.into());
        ui.set_setup_body(body.into());
        ui.set_setup_icon(icon);
        ui.set_setup_button(
            if declined {
                "Повторить"
            } else {
                button
            }
            .into(),
        );
        ui.set_setup_declined(declined);
        ui.set_setup_secondary(declined);
        ui.set_setup_page(index);
    }
}
