document.querySelectorAll("[data-password-toggle]").forEach((button) => {
    const field = document.getElementById(button.dataset.passwordToggle);
    button.hidden = false;
    button.addEventListener("click", () => {
        const showPassword = field.type === "password";
        field.type = showPassword ? "text" : "password";
        button.textContent = showPassword ? "Скрыть" : "Показать";
    });
});

document.querySelectorAll("form[data-confirm]").forEach((form) => {
    form.addEventListener("submit", (event) => {
        if (!window.confirm(form.dataset.confirm)) {
            event.preventDefault();
        }
    });
});

const notebookMenu = document.querySelector("[data-notebook-menu]");
if (notebookMenu) {
    const toggle = notebookMenu.querySelector("button");
    const panel = notebookMenu.querySelector("#catalog-menu");
    let pinned = false;

    function setMenu(open) {
        panel.hidden = !open;
        toggle.setAttribute("aria-expanded", String(open));
        if (!open) {
            pinned = false;
        }
    }

    setMenu(false);
    toggle.hidden = false;
    notebookMenu.addEventListener("pointerenter", (event) => {
        if (event.pointerType === "mouse" && window.matchMedia("(hover: hover)").matches) {
            setMenu(true);
        }
    });
    notebookMenu.addEventListener("pointerleave", () => {
        if (!pinned && !panel.contains(document.activeElement)) {
            setMenu(false);
        }
    });
    toggle.addEventListener("click", () => {
        if (pinned) {
            setMenu(false);
        } else {
            pinned = true;
            setMenu(true);
        }
    });
    notebookMenu.addEventListener("focusout", (event) => {
        if (!notebookMenu.contains(event.relatedTarget)) {
            setMenu(false);
        }
    });
    document.addEventListener("pointerdown", (event) => {
        if (!notebookMenu.contains(event.target)) {
            setMenu(false);
        }
    });
    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && !panel.hidden) {
            setMenu(false);
            toggle.focus();
        }
    });
    panel.querySelectorAll('a[href^="#"]').forEach((link) => {
        link.addEventListener("click", () => {
            setMenu(false);
            document.querySelector(link.hash)?.focus({ preventScroll: true });
        });
    });
}
document.querySelectorAll("form[data-ai-processing]").forEach((form) => {
    form.addEventListener("submit", () => {
        form.querySelector("button").disabled = true;
        form.querySelector("[data-ai-wait]").hidden = false;
    });
});
if (document.querySelector("[data-ai-busy]")) {
    window.setTimeout(() => window.location.reload(), 2500);
}
