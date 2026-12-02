(function () {
  "use strict";

  let activeLightbox = null;

  function closeLightbox() {
    if (!activeLightbox) return;
    document.removeEventListener("keydown", activeLightbox.onKeyDown);
    document.body.classList.remove("showcase-modal-open");
    activeLightbox.overlay.remove();
    activeLightbox = null;
  }

  function openLightbox(items, startIndex) {
    closeLightbox();

    let currentIndex = startIndex;

    const overlay = document.createElement("div");
    overlay.className = "showcase-lightbox-overlay";
    overlay.setAttribute("role", "dialog");
    overlay.setAttribute("aria-modal", "true");
    overlay.setAttribute("aria-label", "Screenshot Inspector");

    const dialog = document.createElement("div");
    dialog.className = "showcase-lightbox-dialog";

    const header = document.createElement("div");
    header.className = "showcase-lightbox-header";

    const metaWrap = document.createElement("div");
    metaWrap.className = "showcase-lightbox-meta";

    const counterEl = document.createElement("span");
    counterEl.className = "showcase-lightbox-counter";

    const captionEl = document.createElement("span");
    captionEl.className = "showcase-lightbox-caption";

    metaWrap.appendChild(counterEl);
    metaWrap.appendChild(captionEl);

    const actions = document.createElement("div");
    actions.className = "showcase-lightbox-actions";

    const prevBtn = document.createElement("button");
    prevBtn.type = "button";
    prevBtn.className = "showcase-lightbox-btn";
    prevBtn.title = "Previous screenshot (Left Arrow)";
    prevBtn.setAttribute("aria-label", "Previous screenshot");
    prevBtn.innerHTML = "&#8592;";

    const nextBtn = document.createElement("button");
    nextBtn.type = "button";
    nextBtn.className = "showcase-lightbox-btn";
    nextBtn.title = "Next screenshot (Right Arrow)";
    nextBtn.setAttribute("aria-label", "Next screenshot");
    nextBtn.innerHTML = "&#8594;";

    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "showcase-lightbox-btn is-close";
    closeBtn.title = "Close (Esc)";
    closeBtn.setAttribute("aria-label", "Close");
    closeBtn.innerHTML = "&#10005;";

    if (items.length > 1) {
      actions.appendChild(prevBtn);
      actions.appendChild(nextBtn);
    }
    actions.appendChild(closeBtn);

    header.appendChild(metaWrap);
    header.appendChild(actions);

    const body = document.createElement("div");
    body.className = "showcase-lightbox-body";

    const imgEl = document.createElement("img");
    imgEl.className = "showcase-lightbox-img";
    body.appendChild(imgEl);

    dialog.appendChild(header);
    dialog.appendChild(body);
    overlay.appendChild(dialog);

    function render(index) {
      currentIndex = (index + items.length) % items.length;
      const item = items[currentIndex];
      imgEl.src = item.src;
      imgEl.alt = item.alt || "";
      counterEl.textContent = items.length > 1 ? `${currentIndex + 1} / ${items.length}` : "PREVIEW";
      captionEl.textContent = item.caption || item.alt || "Screenshot";
    }

    prevBtn.addEventListener("click", () => render(currentIndex - 1));
    nextBtn.addEventListener("click", () => render(currentIndex + 1));
    closeBtn.addEventListener("click", closeLightbox);

    overlay.addEventListener("click", (e) => {
      if (e.target === overlay) {
        closeLightbox();
      }
    });

    function onKeyDown(e) {
      if (e.key === "Escape") {
        closeLightbox();
      } else if (e.key === "ArrowLeft" && items.length > 1) {
        render(currentIndex - 1);
      } else if (e.key === "ArrowRight" && items.length > 1) {
        render(currentIndex + 1);
      }
    }

    document.addEventListener("keydown", onKeyDown);
    document.body.classList.add("showcase-modal-open");
    document.body.appendChild(overlay);

    render(startIndex);
    activeLightbox = { overlay, onKeyDown };
  }

  function initShowcaseLightbox() {
    closeLightbox();

    const figures = Array.from(document.querySelectorAll("figure.showcase-card"));
    if (figures.length === 0) return;

    const items = figures
      .map((fig) => {
        const img = fig.querySelector("img");
        if (!img) return null;
        const captionNode = fig.querySelector("figcaption");
        return {
          fig,
          img,
          src: img.currentSrc || img.getAttribute("src"),
          alt: img.getAttribute("alt") || "",
          caption: captionNode ? captionNode.textContent.trim() : img.getAttribute("alt") || "",
        };
      })
      .filter(Boolean);

    items.forEach((item, idx) => {
      if (item.img.dataset.lightboxBound === "1") return;
      item.img.dataset.lightboxBound = "1";
      item.img.style.cursor = "zoom-in";
      item.img.addEventListener("click", () => openLightbox(items, idx));
    });
  }

  if (typeof document$ !== "undefined" && document$.subscribe) {
    document$.subscribe(initShowcaseLightbox);
  } else if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initShowcaseLightbox);
  } else {
    initShowcaseLightbox();
  }
})();
