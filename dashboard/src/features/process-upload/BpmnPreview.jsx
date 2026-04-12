import { useEffect, useRef, useState } from 'react';
import BpmnViewer from 'bpmn-js/lib/NavigatedViewer';
import zeebeModdle from 'zeebe-bpmn-moddle/resources/zeebe.json';

export default function BpmnPreview({ xml, title = 'Preview' }) {
    const containerRef = useRef(null);
    const viewerRef = useRef(null);

    const [status, setStatus] = useState('idle');
    const [details, setDetails] = useState('');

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
                return;
            }

            try {
                const result = await viewer.importXML(xml);
                const canvas = viewer.get('canvas');
                const elementRegistry = viewer.get('elementRegistry');

                canvas.resized();
                canvas.zoom('fit-viewport');

                const root = canvas.getRootElement();
                const count = elementRegistry.getAll().length;

                setStatus('success');
                setDetails(
                    `Root: ${root?.id || 'n/a'} · ${count} elements · ${result?.warnings?.length || 0} warnings`
                );
            } catch (error) {
                console.error(`${title} import failed`, error);
                setStatus('error');
                setDetails(error?.message || 'Failed to render BPMN');
            }
        };

        run();
    }, [xml, title]);

    return (
        <section className="diagram-section">
            <div className="diagram-section__header">
                <h3 className="diagram-section__title">{title}</h3>
                {xml ? (
                    <div className="diagram-meta">
            <span className={`diagram-meta__badge diagram-meta__badge--${status}`}>
              {status}
            </span>
                        {details ? <span className="diagram-meta__details">{details}</span> : null}
                    </div>
                ) : null}
            </div>

            {!xml ? (
                <div className="preview-empty">
                    <div className="preview-empty__icon">◇</div>
                    <p className="preview-empty__title">No BPMN loaded</p>
                    <p className="preview-empty__copy">
                        Здесь появится диаграмма после загрузки или rewrite.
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