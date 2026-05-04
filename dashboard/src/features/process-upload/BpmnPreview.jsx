import { useCallback, useEffect, useRef, useState } from 'react';
import BpmnViewer from 'bpmn-js/lib/NavigatedViewer';
import zeebeModdle from 'zeebe-bpmn-moddle/resources/zeebe.json';

export default function BpmnPreview({ xml, title = 'Preview', compact = false }) {
  const containerRef = useRef(null);
  const viewerRef = useRef(null);

  const [status, setStatus] = useState('idle');
  const [details, setDetails] = useState('');

  const fitAndCenterDiagram = useCallback((viewer) => {
    if (!viewer) return;

    const canvas = viewer.get('canvas');

    requestAnimationFrame(() => {
      canvas.resized();

      const viewbox = canvas.viewbox();
      const inner = viewbox?.inner;
      const outer = viewbox?.outer;

      if (!inner || !outer || !inner.width || !inner.height) {
        canvas.zoom('fit-viewport', 'auto');
        return;
      }

      const padding = compact ? 0.9 : 0.94;

      const scale = Math.min(
          outer.width / inner.width,
          outer.height / inner.height
      ) * padding;

      const width = outer.width / scale;
      const height = outer.height / scale;

      canvas.viewbox({
        x: inner.x - (width - inner.width) / 2,
        y: inner.y - (height - inner.height) / 2,
        width,
        height,
      });
    });
  }, [compact]);

  useEffect(() => {
    if (!containerRef.current) return;

    const viewer = new BpmnViewer({
      container: containerRef.current,
      moddleExtensions: {
        zeebe: zeebeModdle,
      },
    });

    viewerRef.current = viewer;

    return () => {
      viewer.destroy();
      viewerRef.current = null;
    };
  }, []);

  useEffect(() => {
    const run = async () => {
      const viewer = viewerRef.current;
      if (!viewer) return;

      if (!xml || !xml.trim()) {
        setStatus('idle');
        setDetails('');
        if (containerRef.current) {
          containerRef.current.innerHTML = '';
        }
        return;
      }

      try {
        setStatus('loading');
        setDetails('');

        await viewer.importXML(xml);

        const canvas = viewer.get('canvas');
        const elementRegistry = viewer.get('elementRegistry');
        const root = canvas.getRootElement();
        const count = elementRegistry.getAll().length;

        fitAndCenterDiagram(viewer);

        setStatus('success');
        setDetails(`Root: ${root?.id || 'n/a'} · ${count} elements`);
      } catch (error) {
        console.error(`${title} import failed`, error);
        setStatus('error');
        setDetails(error?.message || 'Failed to render BPMN');
      }
    };

    run();
  }, [xml, title, fitAndCenterDiagram]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    const observer = new ResizeObserver(() => {
      if (viewerRef.current && xml?.trim()) {
        fitAndCenterDiagram(viewerRef.current);
      }
    });

    observer.observe(container);

    return () => observer.disconnect();
  }, [xml, fitAndCenterDiagram]);

  if (compact) {
    return !xml ? (
        <div className="preview-empty preview-empty--compact">
          <p className="preview-empty__title">No BPMN loaded</p>
        </div>
    ) : (
        <div className="preview-wrapper preview-wrapper--compact">
          <div ref={containerRef} className="bpmn-canvas bpmn-canvas--compact" />
        </div>
    );
  }

  return (
      <section className="diagram-section">
        {title ? (
            <div className="diagram-section__header">
              <h3 className="diagram-section__title">{title}</h3>

              <div className="diagram-meta">
            <span className={`diagram-meta__badge diagram-meta__badge--${status}`}>
              {status}
            </span>
                {details ? <span className="diagram-meta__details">{details}</span> : null}
              </div>
            </div>
        ) : null}

        {!xml ? (
            <div className="preview-empty">
              <div className="preview-empty__icon">◇</div>
              <p className="preview-empty__title">No BPMN loaded</p>
              <p className="preview-empty__copy">
                The diagram will appear here after file selection and rewrite.
              </p>
            </div>
        ) : (
            <div className="preview-wrapper">
              <div ref={containerRef} className="bpmn-canvas" />
            </div>
        )}
      </section>
  );
}