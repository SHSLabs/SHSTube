function shsRemoveClass(names, selector, behavior) {
    if (!names || behavior || !/^[\w|-]+$/.test(names)) return;
    const classes = names.split('|').filter(Boolean);
    function remove() {
        for (const name of classes) {
            const nodes = selector ? document.querySelectorAll(selector) : Array.from(document.getElementsByClassName(name));
            for (const node of nodes) node.classList.remove(name);
        }
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', remove, {once:true});
    else remove();
}
