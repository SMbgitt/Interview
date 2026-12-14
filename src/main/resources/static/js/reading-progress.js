(() => {
    const visit = document.querySelector("[data-reading-visit]");
    if (!visit) return;

    const record = () => fetch(visit.action, {
        method: "POST",
        body: new URLSearchParams(new FormData(visit)),
        keepalive: true
    }).catch(() => {
        // This is a convenience marker. The explicit mark-as-read form still works.
    });

    record();
    window.addEventListener("pageshow", event => {
        if (event.persisted) record();
    });
})();
