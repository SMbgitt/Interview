(() => {
    const systemTheme = window.matchMedia("(prefers-color-scheme: dark)");
    const key = "interview.catalog.theme";
    let preference;
    try {
        preference = localStorage.getItem(key);
    } catch {
        // The system theme still works when storage is disabled.
    }

    function applyTheme() {
        const theme = preference === "day" || preference === "night"
            ? preference
            : (systemTheme.matches ? "night" : "day");
        document.documentElement.dataset.catalogTheme = theme;
        const toggle = document.querySelector("[data-theme-toggle]");
        if (toggle) {
            toggle.setAttribute("aria-pressed", String(theme === "night"));
        }
    }

    applyTheme();
    systemTheme.addEventListener("change", applyTheme);
    document.addEventListener("DOMContentLoaded", () => {
        const toggle = document.querySelector("[data-theme-toggle]");
        applyTheme();
        toggle.hidden = false;
        toggle.addEventListener("click", () => {
            preference = document.documentElement.dataset.catalogTheme === "night" ? "day" : "night";
            try {
                localStorage.setItem(key, preference);
            } catch {
                // Allow a temporary theme selection without storage.
            }
            applyTheme();
        });
    });
})();
