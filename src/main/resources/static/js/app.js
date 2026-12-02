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
