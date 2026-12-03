import React, { useEffect, useRef, useState } from 'react';
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js';
import { ARMOR_PALETTES, GodotProjectConfig } from '../godot/types';

export type PreviewPose = 'idle' | 'run' | 'attack' | 'skill';

interface GodotHeroineViewportProps {
  config: GodotProjectConfig;
}

function createLoftedGeometry(
  rings: Array<[number, number, number, number]>,
  segments = 24
): THREE.BufferGeometry {
  const positions: number[] = [];
  const uvs: number[] = [];
  const indices: number[] = [];

  for (let r = 0; r < rings.length; r++) {
    const [y, rx, rz, zOffset] = rings[r];
    const v = r / Math.max(1, rings.length - 1);
    for (let s = 0; s <= segments; s++) {
      const u = s / segments;
      const theta = u * Math.PI * 2;
      positions.push(Math.cos(theta) * rx, y, Math.sin(theta) * rz + zOffset);
      uvs.push(u, v);
    }
  }

  const stride = segments + 1;
  for (let r = 0; r < rings.length - 1; r++) {
    for (let s = 0; s < segments; s++) {
      const a = r * stride + s;
      const b = a + 1;
      const c = (r + 1) * stride + s;
      const d = c + 1;
      indices.push(a, b, d, a, d, c);
    }
  }

  const geom = new THREE.BufferGeometry();
  geom.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
  geom.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
  geom.setIndex(indices);
  geom.computeVertexNormals();
  return geom;
}

function createSkinTexture(baseHex: string, maxAniso: number): THREE.CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = baseHex;
  ctx.fillRect(0, 0, 128, 128);

  const img = ctx.getImageData(0, 0, 128, 128);
  for (let i = 0; i < img.data.length; i += 4) {
    const jitter = (Math.random() - 0.5) * 8;
    img.data[i] = Math.max(0, Math.min(255, img.data[i] + jitter));
    img.data[i + 1] = Math.max(0, Math.min(255, img.data[i + 1] + jitter * 0.85));
    img.data[i + 2] = Math.max(0, Math.min(255, img.data[i + 2] + jitter * 0.7));
  }
  ctx.putImageData(img, 0, 0);

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = maxAniso;
  return tex;
}

function createIrisTexture(irisHex: string, maxAniso: number): THREE.CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 128;
  canvas.height = 128;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = irisHex;
  ctx.fillRect(0, 0, 128, 128);

  const grad = ctx.createRadialGradient(64, 64, 10, 64, 64, 60);
  grad.addColorStop(0, '#07090d');
  grad.addColorStop(0.32, '#07090d');
  grad.addColorStop(0.38, irisHex);
  grad.addColorStop(0.82, irisHex);
  grad.addColorStop(1, '#0c1118');
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 128, 128);

  ctx.strokeStyle = 'rgba(255,255,255,0.16)';
  ctx.lineWidth = 1;
  for (let i = 0; i < 24; i++) {
    const a = (i / 24) * Math.PI * 2;
    ctx.beginPath();
    ctx.moveTo(64 + Math.cos(a) * 22, 64 + Math.sin(a) * 22);
    ctx.lineTo(64 + Math.cos(a) * 48, 64 + Math.sin(a) * 48);
    ctx.stroke();
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = maxAniso;
  return tex;
}

function createStoneFloorTexture(maxAniso: number): THREE.CanvasTexture {
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 256;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = '#252a34';
  ctx.fillRect(0, 0, 256, 256);

  ctx.strokeStyle = 'rgba(10, 14, 20, 0.55)';
  ctx.lineWidth = 2;
  for (let y = 0; y < 256; y += 32) {
    for (let x = 0; x < 256; x += 32) {
      const shade = 34 + Math.floor(Math.random() * 14);
      ctx.fillStyle = `rgb(${shade}, ${shade + 4}, ${shade + 11})`;
      ctx.fillRect(x + 1, y + 1, 30, 30);
      ctx.strokeRect(x, y, 32, 32);
    }
  }

  const tex = new THREE.CanvasTexture(canvas);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(6, 6);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = maxAniso;
  return tex;
}

export const GodotHeroineViewport: React.FC<GodotHeroineViewportProps> = ({ config }) => {
  const mountRef = useRef<HTMLDivElement | null>(null);
  const [pose, setPose] = useState<PreviewPose>('idle');
  const [dockCollapsed, setDockCollapsed] = useState(false);
  const [contextLost, setContextLost] = useState(false);

  const poseRef = useRef<PreviewPose>('idle');
  poseRef.current = pose;

  const rebuildHeroineRef = useRef<((cfg: GodotProjectConfig) => void) | null>(null);

  useEffect(() => {
    const container = mountRef.current;
    if (!container) return;

    const isSoftwareGl = (() => {
      const probe = document.createElement('canvas');
      const gl = probe.getContext('webgl2');
      if (!gl) return true;
      const ext = gl.getExtension('WEBGL_debug_renderer_info');
      const param = ext ? ext.UNMASKED_RENDERER_WEBGL : gl.RENDERER;
      const gpu = String(gl.getParameter(param));
      gl.getExtension('WEBGL_lose_context')?.loseContext();
      return /SwiftShader|llvmpipe|softpipe|Software|Basic Render/i.test(gpu);
    })();

    const renderer = new THREE.WebGLRenderer({
      antialias: !isSoftwareGl,
      powerPreference: 'high-performance',
    });
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.12;
    renderer.setPixelRatio(isSoftwareGl ? 1 : Math.min(window.devicePixelRatio, 2));
    renderer.shadowMap.enabled = !isSoftwareGl;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    renderer.setSize(container.clientWidth || 800, container.clientHeight || 560);
    container.appendChild(renderer.domElement);

    const handleContextLost = (e: Event) => {
      e.preventDefault();
      setContextLost(true);
    };
    const handleContextRestored = () => {
      setContextLost(false);
    };
    renderer.domElement.addEventListener('webglcontextlost', handleContextLost);
    renderer.domElement.addEventListener('webglcontextrestored', handleContextRestored);

    const scene = new THREE.Scene();
    scene.background = new THREE.Color('#0f1623');
    scene.fog = new THREE.FogExp2('#0f1623', 0.032);

    const pmrem = new THREE.PMREMGenerator(renderer);
    const envTex = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
    scene.environment = envTex;
    pmrem.dispose();

    const camera = new THREE.PerspectiveCamera(
      42,
      (container.clientWidth || 800) / (container.clientHeight || 560),
      0.1,
      100
    );
    camera.position.set(0.75, 1.55, 3.05);

    const controls = new OrbitControls(camera, renderer.domElement);
    controls.target.set(0, 1.05, 0);
    controls.enableDamping = !isSoftwareGl;
    controls.dampingFactor = 0.07;
    controls.minDistance = 1.4;
    controls.maxDistance = 6.2;
    controls.maxPolarAngle = Math.PI * 0.49;
    controls.minPolarAngle = 0.25;
    controls.update();

    // 3-Point Studio + Sanctuary Lighting Rig
    const hemi = new THREE.HemisphereLight(0x88b4e6, 0x3b2c22, 0.72);
    scene.add(hemi);

    const sunLight = new THREE.DirectionalLight(0xffe6c7, 1.85);
    sunLight.position.set(4.5, 7.5, 4.2);
    sunLight.castShadow = !isSoftwareGl;
    sunLight.shadow.mapSize.set(1024, 1024);
    sunLight.shadow.camera.left = -4;
    sunLight.shadow.camera.right = 4;
    sunLight.shadow.camera.top = 4;
    sunLight.shadow.camera.bottom = -4;
    sunLight.shadow.bias = -0.0005;
    sunLight.shadow.normalBias = 0.02;
    scene.add(sunLight);

    const rimLight = new THREE.DirectionalLight(0x6eb6ff, 1.05);
    rimLight.position.set(-3.5, 3.8, -4.0);
    scene.add(rimLight);

    const fireLight = new THREE.PointLight(0xff8e3c, 2.2, 11, 2);
    fireLight.position.set(-2.5, 1.1, -1.6);
    scene.add(fireLight);

    // Sanctuary Environment Grounding (Zero floating)
    const maxAniso = renderer.capabilities.getMaxAnisotropy();
    const stoneTex = createStoneFloorTexture(maxAniso);

    const groundMat = new THREE.MeshStandardMaterial({
      color: 0x1b2330,
      roughness: 0.92,
      metalness: 0.04,
    });
    const ground = new THREE.Mesh(new THREE.CircleGeometry(28, 48), groundMat);
    ground.rotation.x = -Math.PI / 2;
    ground.position.y = -0.02;
    ground.receiveShadow = true;
    scene.add(ground);

    const daisMat = new THREE.MeshStandardMaterial({
      map: stoneTex,
      roughness: 0.78,
      metalness: 0.08,
    });
    const dais = new THREE.Mesh(new THREE.CylinderGeometry(3.8, 4.1, 0.14, 48), daisMat);
    dais.position.y = -0.07;
    dais.receiveShadow = true;
    scene.add(dais);

    // Subtle Contact Shadow Disc under Heroine
    const contactCanvas = document.createElement('canvas');
    contactCanvas.width = 128;
    contactCanvas.height = 128;
    const cctx = contactCanvas.getContext('2d')!;
    const cgrad = cctx.createRadialGradient(64, 64, 4, 64, 64, 60);
    cgrad.addColorStop(0, 'rgba(0,0,0,0.58)');
    cgrad.addColorStop(1, 'rgba(0,0,0,0)');
    cctx.fillStyle = cgrad;
    cctx.fillRect(0, 0, 128, 128);
    const contactTex = new THREE.CanvasTexture(contactCanvas);
    const contactShadow = new THREE.Mesh(
      new THREE.PlaneGeometry(1.15, 1.15),
      new THREE.MeshBasicMaterial({ map: contactTex, transparent: true, depthWrite: false })
    );
    contactShadow.rotation.x = -Math.PI / 2;
    contactShadow.position.y = 0.005;
    scene.add(contactShadow);

    // Ancient Ruin Pillars & Mana Obelisk in Background
    const pillarMat = new THREE.MeshStandardMaterial({ color: 0x3b4252, roughness: 0.85, metalness: 0.05 });
    for (let i = 0; i < 6; i++) {
      const ang = (i / 6) * Math.PI * 2 + 0.5;
      const h = i % 2 === 0 ? 3.8 : 2.3;
      const pillar = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.34, h, 14), pillarMat);
      pillar.position.set(Math.cos(ang) * 4.8, h * 0.5 - 0.02, Math.sin(ang) * 4.8);
      pillar.castShadow = !isSoftwareGl;
      pillar.receiveShadow = true;
      scene.add(pillar);
    }

    const obeliskGroup = new THREE.Group();
    obeliskGroup.position.set(3.1, 0, -2.8);
    const obBase = new THREE.Mesh(new THREE.BoxGeometry(0.95, 0.45, 0.95), pillarMat);
    obBase.position.y = 0.22;
    obeliskGroup.add(obBase);
    const crystalMat = new THREE.MeshStandardMaterial({
      color: 0x3ab8ff,
      emissive: 0x1d8be0,
      emissiveIntensity: 1.6,
      roughness: 0.18,
      metalness: 0.2,
    });
    const obCrystal = new THREE.Mesh(new THREE.ConeGeometry(0.26, 1.45, 6), crystalMat);
    obCrystal.position.y = 1.35;
    obeliskGroup.add(obCrystal);
    scene.add(obeliskGroup);

    // Arcane Nova Ring (visible during 'skill' pose)
    const novaRingMat = new THREE.MeshBasicMaterial({
      color: 0x4cc9f0,
      transparent: true,
      opacity: 0.0,
      side: THREE.DoubleSide,
    });
    const novaRing = new THREE.Mesh(new THREE.RingGeometry(0.55, 0.85, 36), novaRingMat);
    novaRing.rotation.x = -Math.PI / 2;
    novaRing.position.y = 0.06;
    scene.add(novaRing);

    // Dynamic Heroine Rig Container
    const heroineRoot = new THREE.Group();
    scene.add(heroineRoot);

    interface RigJoints {
      hips: THREE.Group;
      spine: THREE.Group;
      chest: THREE.Group;
      head: THREE.Group;
      upperArmL: THREE.Group;
      upperArmR: THREE.Group;
      forearmL: THREE.Group;
      forearmR: THREE.Group;
      thighL: THREE.Group;
      thighR: THREE.Group;
      shinL: THREE.Group;
      shinR: THREE.Group;
      hairStrands: THREE.Group[];
      cloakPanels: THREE.Group[];
      slashArc: THREE.Mesh;
    }

    let currentRig: RigJoints | null = null;
    const disposableResources: Array<{ dispose: () => void }> = [
      stoneTex,
      contactTex,
      groundMat,
      daisMat,
      pillarMat,
      crystalMat,
      novaRingMat,
    ];

    const buildHeroineMesh = (cfg: GodotProjectConfig) => {
      while (heroineRoot.children.length > 0) {
        const ch = heroineRoot.children[0];
        heroineRoot.remove(ch);
      }

      const pal = ARMOR_PALETTES[cfg.armorTheme];
      const skinTex = createSkinTexture(cfg.skinTone, maxAniso);
      const irisTex = createIrisTexture(cfg.eyeColor, maxAniso);
      disposableResources.push(skinTex, irisTex);

      const matSkin = new THREE.MeshPhysicalMaterial({
        map: skinTex,
        roughness: 0.46,
        metalness: 0.0,
        sheen: 0.35,
        sheenRoughness: 0.6,
        sheenColor: new THREE.Color(0xffb59e),
      });
      const matLip = new THREE.MeshStandardMaterial({
        color: new THREE.Color(cfg.skinTone).lerp(new THREE.Color('#b8444b'), 0.45),
        roughness: 0.28,
        metalness: 0.0,
      });
      const matHair = new THREE.MeshStandardMaterial({
        color: cfg.hairColor,
        roughness: 0.35,
        metalness: 0.14,
      });
      const matEye = new THREE.MeshStandardMaterial({
        map: irisTex,
        roughness: 0.1,
        metalness: 0.05,
      });
      const matSclera = new THREE.MeshStandardMaterial({ color: 0xf7f4f0, roughness: 0.12 });
      const matCorset = new THREE.MeshStandardMaterial({
        color: pal.primary,
        roughness: 0.52,
        metalness: 0.08,
      });
      const matLeather = new THREE.MeshStandardMaterial({
        color: pal.secondary,
        roughness: 0.62,
        metalness: 0.06,
      });
      const matSteel = new THREE.MeshStandardMaterial({
        color: pal.metal,
        roughness: 0.22,
        metalness: 0.9,
      });
      const matGold = new THREE.MeshStandardMaterial({
        color: pal.accent,
        roughness: 0.2,
        metalness: 0.92,
      });
      const matCloak = new THREE.MeshStandardMaterial({
        color: pal.cloak,
        roughness: 0.84,
        side: THREE.DoubleSide,
      });

      const addMesh = (
        parent: THREE.Object3D,
        geom: THREE.BufferGeometry,
        mat: THREE.Material,
        pos: [number, number, number] = [0, 0, 0],
        rot: [number, number, number] = [0, 0, 0]
      ) => {
        const m = new THREE.Mesh(geom, mat);
        m.position.set(pos[0], pos[1], pos[2]);
        m.rotation.set(rot[0], rot[1], rot[2]);
        m.castShadow = !isSoftwareGl;
        m.receiveShadow = true;
        parent.add(m);
        disposableResources.push(geom);
        return m;
      };

      const hips = new THREE.Group();
      hips.position.set(0, 0.95, 0);
      heroineRoot.add(hips);

      const spine = new THREE.Group();
      spine.position.set(0, 0.12, 0);
      hips.add(spine);

      const chest = new THREE.Group();
      chest.position.set(0, 0.18, 0);
      spine.add(chest);

      const neck = new THREE.Group();
      neck.position.set(0, 0.23, 0);
      chest.add(neck);

      const head = new THREE.Group();
      head.position.set(0, 0.11, 0.01);
      neck.add(head);

      // Pelvis & Pleated Battle Skirt Tassets
      addMesh(
        hips,
        createLoftedGeometry([
          [0.08, 0.145, 0.105, 0],
          [0.02, 0.165, 0.118, 0.015],
          [-0.08, 0.148, 0.105, 0.01],
        ]),
        matLeather
      );

      const cloakPanels: THREE.Group[] = [];
      for (let i = 0; i < 6; i++) {
        const ang = (i / 6) * Math.PI * 2;
        const tasset = new THREE.Group();
        tasset.position.set(Math.sin(ang) * 0.145, -0.02, Math.cos(ang) * 0.105);
        tasset.rotation.y = ang;
        hips.add(tasset);
        addMesh(
          tasset,
          createLoftedGeometry([
            [0.17, 0.07, 0.009, 0],
            [0.0, 0.09, 0.01, -0.015],
            [-0.17, 0.11, 0.008, -0.03],
          ], 12),
          i % 2 === 0 ? matCorset : matLeather,
          [0, -0.17, 0.01]
        );
        cloakPanels.push(tasset);
      }

      // Sculpted Female Waist & Torso
      addMesh(
        spine,
        createLoftedGeometry([
          [-0.04, 0.132, 0.095, 0],
          [0.04, 0.112, 0.085, 0.004],
          [0.14, 0.132, 0.098, 0.008],
        ]),
        matCorset
      );

      addMesh(
        chest,
        createLoftedGeometry([
          [-0.04, 0.132, 0.098, 0.008],
          [0.05, 0.156, 0.118, 0.026],
          [0.13, 0.162, 0.106, 0.012],
          [0.21, 0.145, 0.084, 0],
        ]),
        matCorset
      );

      // Upper Collarbone Skin & Gold Trim
      addMesh(
        chest,
        createLoftedGeometry([
          [0.15, 0.125, 0.075, 0.006],
          [0.22, 0.095, 0.062, 0],
        ]),
        matSkin
      );
      addMesh(
        chest,
        createLoftedGeometry([
          [0.08, 0.159, 0.117, 0.016],
          [0.105, 0.162, 0.118, 0.016],
        ]),
        matGold
      );
      addMesh(hips, new THREE.BoxGeometry(0.06, 0.045, 0.018), matGold, [0, 0.06, 0.118]);

      // Neck
      addMesh(
        neck,
        createLoftedGeometry([
          [-0.02, 0.056, 0.056, 0],
          [0.06, 0.048, 0.049, 0],
          [0.12, 0.051, 0.053, 0.005],
        ]),
        matSkin
      );

      // Sculpted Realistic Female Head & Face
      addMesh(
        head,
        createLoftedGeometry([
          [0.0, 0.036, 0.042, 0.018],
          [0.03, 0.062, 0.068, 0.022],
          [0.075, 0.074, 0.082, 0.018],
          [0.125, 0.078, 0.088, 0.012],
          [0.175, 0.076, 0.086, 0.004],
          [0.215, 0.062, 0.072, -0.004],
          [0.24, 0.025, 0.03, -0.006],
        ]),
        matSkin
      );

      // Nose, Lips, Eyes, Brows, Ears
      addMesh(head, new THREE.ConeGeometry(0.012, 0.042, 6), matSkin, [0, 0.105, 0.086], [-0.32, 0, 0]);
      const ul = addMesh(head, new THREE.SphereGeometry(0.016, 14, 10), matLip, [0, 0.066, 0.081]);
      ul.scale.set(1.35, 0.45, 0.65);
      const ll = addMesh(head, new THREE.SphereGeometry(0.015, 14, 10), matLip, [0, 0.056, 0.079]);
      ll.scale.set(1.2, 0.48, 0.68);

      for (const side of [-1, 1]) {
        const ex = side * 0.031;
        addMesh(head, new THREE.SphereGeometry(0.0135, 14, 12), matSclera, [ex, 0.128, 0.074]);
        const iris = addMesh(head, new THREE.SphereGeometry(0.0085, 14, 12), matEye, [ex, 0.128, 0.083]);
        iris.scale.set(1, 1, 0.55);
        addMesh(head, new THREE.BoxGeometry(0.03, 0.0045, 0.006), matHair, [ex, 0.148, 0.084], [0, 0, side * -0.14]);
        const ear = addMesh(head, new THREE.SphereGeometry(0.015, 10, 10), matSkin, [side * 0.076, 0.118, -0.002]);
        ear.scale.set(0.45, 1.0, 0.75);
      }

      // Layered Hair System
      addMesh(
        head,
        createLoftedGeometry([
          [0.115, 0.078, 0.088, -0.012],
          [0.175, 0.083, 0.094, -0.006],
          [0.222, 0.068, 0.078, -0.005],
          [0.252, 0.025, 0.032, -0.006],
        ], 20),
        matHair
      );

      const hairStrands: THREE.Group[] = [];
      for (const side of [-1, 1]) {
        const bangPivot = new THREE.Group();
        bangPivot.position.set(side * 0.062, 0.185, 0.052);
        head.add(bangPivot);
        addMesh(
          bangPivot,
          createLoftedGeometry([
            [0, 0.026, 0.018, 0],
            [-0.08, 0.022, 0.016, 0.005],
            [-0.17, 0.01, 0.01, 0.012],
          ], 10),
          matHair
        );
        hairStrands.push(bangPivot);
      }

      if (cfg.hairStyle === 'high_ponytail') {
        addMesh(head, new THREE.TorusGeometry(0.028, 0.008, 10, 18), matGold, [0, 0.19, -0.09]);
        const tail = new THREE.Group();
        tail.position.set(0, 0.19, -0.095);
        head.add(tail);
        addMesh(
          tail,
          createLoftedGeometry([
            [0, 0.032, 0.032, 0],
            [-0.16, 0.052, 0.045, -0.04],
            [-0.42, 0.028, 0.028, -0.07],
          ], 14),
          matHair
        );
        hairStrands.push(tail);
      } else {
        const lenScale = cfg.hairStyle === 'long_wavy' ? 0.46 : 0.34;
        for (let i = 0; i < 5; i++) {
          const t = i / 4 - 0.5;
          const strandPivot = new THREE.Group();
          strandPivot.position.set(t * 0.11, 0.16, -0.068 + Math.abs(t) * 0.025);
          head.add(strandPivot);
          addMesh(
            strandPivot,
            createLoftedGeometry([
              [0, 0.036, 0.026, 0],
              [-lenScale * 0.45, 0.042, 0.03, -0.035],
              [-lenScale, 0.022, 0.018, -0.05],
            ], 12),
            matHair
          );
          hairStrands.push(strandPivot);
        }
      }

      // Billowing Cloak
      const cloakPivot = new THREE.Group();
      cloakPivot.position.set(0, 0.2, -0.09);
      chest.add(cloakPivot);
      addMesh(
        cloakPivot,
        createLoftedGeometry([
          [0.46, 0.19, 0.011, 0],
          [0.0, 0.23, 0.012, -0.015],
          [-0.46, 0.27, 0.009, -0.03],
        ], 12),
        matCloak,
        [0, -0.46, -0.02]
      );
      cloakPanels.push(cloakPivot);

      // Arms, Pauldrons, Bracers & Longsword
      const buildArm = (side: -1 | 1) => {
        const shoulder = new THREE.Group();
        shoulder.position.set(side * 0.175, 0.185, 0);
        chest.add(shoulder);
        addMesh(
          shoulder,
          createLoftedGeometry([
            [0.04, 0.068, 0.072, 0],
            [0.0, 0.082, 0.086, 0],
            [-0.05, 0.065, 0.068, 0],
          ], 16),
          matSteel,
          [side * 0.015, 0.01, 0]
        );

        const upperArm = new THREE.Group();
        upperArm.position.set(side * 0.02, -0.02, 0);
        shoulder.add(upperArm);
        addMesh(
          upperArm,
          createLoftedGeometry([
            [0, 0.048, 0.048, 0],
            [-0.14, 0.041, 0.042, 0],
            [-0.27, 0.036, 0.036, 0],
          ], 16),
          matSkin
        );

        const forearm = new THREE.Group();
        forearm.position.set(0, -0.27, 0);
        upperArm.add(forearm);
        addMesh(
          forearm,
          createLoftedGeometry([
            [0, 0.036, 0.036, 0],
            [-0.09, 0.039, 0.037, 0],
            [-0.24, 0.028, 0.026, 0],
          ], 16),
          matLeather
        );

        const hand = new THREE.Group();
        hand.position.set(0, -0.25, 0);
        forearm.add(hand);
        addMesh(
          hand,
          createLoftedGeometry([
            [0, 0.026, 0.02, 0],
            [-0.07, 0.03, 0.016, 0],
            [-0.13, 0.018, 0.01, 0],
          ], 12),
          matSkin
        );

        if (side === 1) {
          const weaponSocket = new THREE.Group();
          weaponSocket.position.set(0, -0.08, 0.02);
          hand.add(weaponSocket);
          addMesh(weaponSocket, new THREE.CylinderGeometry(0.015, 0.014, 0.22, 10), matLeather, [0, 0, 0.02], [Math.PI / 2, 0, 0]);
          addMesh(weaponSocket, new THREE.SphereGeometry(0.024, 12, 10), matGold, [0, 0, -0.1]);
          addMesh(weaponSocket, new THREE.BoxGeometry(0.22, 0.024, 0.032), matGold, [0, 0, 0.13]);
          addMesh(
            weaponSocket,
            createLoftedGeometry([
              [0, 0.028, 0.007, 0],
              [0.62, 0.021, 0.005, 0],
              [0.84, 0.004, 0.002, 0],
            ], 8),
            matSteel,
            [0, 0, 0.145],
            [Math.PI / 2, 0, 0]
          );
        }

        return { upperArm, forearm };
      };

      const leftArm = buildArm(-1);
      const rightArm = buildArm(1);

      // Legs & Knee-High Boots
      const buildLeg = (side: -1 | 1) => {
        const thigh = new THREE.Group();
        thigh.position.set(side * 0.095, -0.05, 0);
        hips.add(thigh);
        addMesh(
          thigh,
          createLoftedGeometry([
            [0.02, 0.082, 0.084, 0],
            [-0.18, 0.068, 0.07, 0.005],
            [-0.41, 0.051, 0.052, 0],
          ], 18),
          matSkin
        );

        const shin = new THREE.Group();
        shin.position.set(0, -0.42, 0);
        thigh.add(shin);
        addMesh(
          shin,
          createLoftedGeometry([
            [0.03, 0.054, 0.056, 0.008],
            [-0.04, 0.052, 0.054, 0.004],
          ], 14),
          matSteel
        );
        addMesh(
          shin,
          createLoftedGeometry([
            [-0.02, 0.053, 0.055, 0],
            [-0.14, 0.056, 0.058, -0.008],
            [-0.31, 0.039, 0.041, 0],
            [-0.41, 0.037, 0.04, 0],
          ], 16),
          matLeather
        );

        const foot = new THREE.Group();
        foot.position.set(0, -0.42, 0);
        shin.add(foot);
        addMesh(
          foot,
          createLoftedGeometry([
            [0.01, 0.038, 0.042, 0.02],
            [-0.04, 0.044, 0.095, 0.045],
            [-0.06, 0.04, 0.088, 0.045],
          ], 14),
          matLeather
        );

        return { thigh, shin };
      };

      const leftLeg = buildLeg(-1);
      const rightLeg = buildLeg(1);

      // Sword Slash Arc Mesh
      const slashGeom = new THREE.RingGeometry(0.95, 1.65, 28, 1, -Math.PI * 0.35, Math.PI * 0.7);
      const slashMat = new THREE.MeshBasicMaterial({
        color: pal.accent,
        transparent: true,
        opacity: 0.72,
        side: THREE.DoubleSide,
      });
      const slashArc = new THREE.Mesh(slashGeom, slashMat);
      slashArc.rotation.x = Math.PI / 2;
      slashArc.position.set(0, 1.05, 0.15);
      slashArc.visible = false;
      heroineRoot.add(slashArc);
      disposableResources.push(slashGeom, slashMat);

      currentRig = {
        hips,
        spine,
        chest,
        head,
        upperArmL: leftArm.upperArm,
        upperArmR: rightArm.upperArm,
        forearmL: leftArm.forearm,
        forearmR: rightArm.forearm,
        thighL: leftLeg.thigh,
        thighR: rightLeg.thigh,
        shinL: leftLeg.shin,
        shinR: rightLeg.shin,
        hairStrands,
        cloakPanels,
        slashArc,
      };
    };

    buildHeroineMesh(config);
    rebuildHeroineRef.current = buildHeroineMesh;

    if (!isSoftwareGl) {
      renderer.compile(scene, camera);
    }

    const clock = new THREE.Clock();
    let frameId = 0;
    let animTime = 0;

    function afterDraw(cb: () => void) {
      const gl = renderer.getContext() as WebGL2RenderingContext;
      const sync = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0);
      gl.flush();
      const poll = () => {
        const state = sync && gl.getSyncParameter(sync, gl.SYNC_STATUS);
        if (state === gl.UNSIGNALED) {
          frameId = window.setTimeout(poll, 5);
        } else {
          if (sync) gl.deleteSync(sync);
          frameId = window.setTimeout(cb, 80);
        }
      };
      frameId = window.setTimeout(poll, 5);
    }

    function tick() {
      const dt = Math.min(clock.getDelta(), 0.05);
      animTime += dt;
      obCrystal.rotation.y += dt * 1.1;
      obCrystal.position.y = 1.35 + Math.sin(animTime * 2.2) * 0.06;
      fireLight.intensity = 2.0 + Math.sin(animTime * 9.0) * 0.35;

      if (currentRig) {
        const p = poseRef.current;
        const r = currentRig;
        const runBlend = p === 'run' ? 1.0 : 0.0;
        const stride = Math.sin(animTime * 7.6);

        if (p === 'attack') {
          const swingT = (Math.sin(animTime * 7.2) + 1) * 0.5;
          r.hips.position.y = THREE.MathUtils.damp(r.hips.position.y, 0.91, 12, dt);
          r.spine.rotation.y = THREE.MathUtils.damp(r.spine.rotation.y, THREE.MathUtils.lerp(-0.48, 0.48, swingT), 14, dt);
          r.upperArmR.rotation.x = THREE.MathUtils.lerp(-1.5, 0.45, swingT);
          r.upperArmR.rotation.z = THREE.MathUtils.lerp(0.7, -0.75, swingT);
          r.forearmR.rotation.x = -0.35;
          r.upperArmL.rotation.x = THREE.MathUtils.damp(r.upperArmL.rotation.x, 0.32, 10, dt);
          r.thighL.rotation.x = THREE.MathUtils.damp(r.thighL.rotation.x, -0.25, 10, dt);
          r.thighR.rotation.x = THREE.MathUtils.damp(r.thighR.rotation.x, 0.25, 10, dt);
          r.slashArc.visible = swingT > 0.25 && swingT < 0.85;
          r.slashArc.rotation.z = -swingT * 1.4;
          novaRingMat.opacity = THREE.MathUtils.damp(novaRingMat.opacity, 0, 10, dt);
        } else if (p === 'skill') {
          r.hips.position.y = THREE.MathUtils.damp(r.hips.position.y, 0.98 + Math.sin(animTime * 4) * 0.03, 10, dt);
          r.spine.rotation.y = THREE.MathUtils.damp(r.spine.rotation.y, 0, 10, dt);
          r.upperArmL.rotation.x = THREE.MathUtils.damp(r.upperArmL.rotation.x, -1.65, 12, dt);
          r.upperArmR.rotation.x = THREE.MathUtils.damp(r.upperArmR.rotation.x, -1.65, 12, dt);
          r.upperArmL.rotation.z = THREE.MathUtils.damp(r.upperArmL.rotation.z, -0.35, 10, dt);
          r.upperArmR.rotation.z = THREE.MathUtils.damp(r.upperArmR.rotation.z, 0.35, 10, dt);
          r.slashArc.visible = false;
          const pulse = (animTime * 1.3) % 1;
          novaRing.scale.setScalar(1 + pulse * 3.2);
          novaRingMat.opacity = (1 - pulse) * 0.78;
        } else {
          r.slashArc.visible = false;
          novaRingMat.opacity = THREE.MathUtils.damp(novaRingMat.opacity, 0, 10, dt);
          r.hips.position.y = THREE.MathUtils.damp(
            r.hips.position.y,
            0.95 + Math.abs(stride) * 0.035 * runBlend + Math.sin(animTime * 2.2) * 0.01,
            12,
            dt
          );
          r.hips.rotation.z = THREE.MathUtils.damp(r.hips.rotation.z, stride * 0.055 * runBlend, 10, dt);
          r.spine.rotation.x = THREE.MathUtils.damp(r.spine.rotation.x, 0.12 * runBlend, 10, dt);
          r.spine.rotation.y = THREE.MathUtils.damp(r.spine.rotation.y, -stride * 0.08 * runBlend, 10, dt);
          r.thighL.rotation.x = THREE.MathUtils.damp(r.thighL.rotation.x, stride * 0.58 * runBlend, 14, dt);
          r.thighR.rotation.x = THREE.MathUtils.damp(r.thighR.rotation.x, -stride * 0.58 * runBlend, 14, dt);
          r.shinL.rotation.x = THREE.MathUtils.damp(r.shinL.rotation.x, Math.max(0, -stride) * 0.62 * runBlend, 14, dt);
          r.shinR.rotation.x = THREE.MathUtils.damp(r.shinR.rotation.x, Math.max(0, stride) * 0.62 * runBlend, 14, dt);
          r.upperArmL.rotation.x = THREE.MathUtils.damp(r.upperArmL.rotation.x, -stride * 0.45 * runBlend, 12, dt);
          r.upperArmR.rotation.x = THREE.MathUtils.damp(r.upperArmR.rotation.x, stride * 0.35 * runBlend - 0.14, 12, dt);
          r.upperArmL.rotation.z = THREE.MathUtils.damp(r.upperArmL.rotation.z, -0.14, 10, dt);
          r.upperArmR.rotation.z = THREE.MathUtils.damp(r.upperArmR.rotation.z, 0.18, 10, dt);
          r.forearmL.rotation.x = THREE.MathUtils.damp(r.forearmL.rotation.x, -0.35 * runBlend - 0.12, 10, dt);
          r.forearmR.rotation.x = THREE.MathUtils.damp(r.forearmR.rotation.x, -0.45 * runBlend - 0.18, 10, dt);
        }

        const wind = Math.sin(animTime * 3.4) * 0.07 + runBlend * 0.32 + (p === 'skill' ? 0.25 : 0);
        for (const s of r.hairStrands) {
          s.rotation.x = THREE.MathUtils.damp(s.rotation.x, wind * 0.65, 8, dt);
        }
        for (const c of r.cloakPanels) {
          c.rotation.x = THREE.MathUtils.damp(c.rotation.x, wind * 0.85, 8, dt);
        }
      }

      controls.update();
      renderer.render(scene, camera);

      if (isSoftwareGl) {
        afterDraw(tick);
      } else {
        frameId = requestAnimationFrame(tick);
      }
    }

    if (isSoftwareGl) {
      afterDraw(tick);
    } else {
      frameId = requestAnimationFrame(tick);
    }

    const handleResize = () => {
      if (!container) return;
      const w = container.clientWidth || 800;
      const h = container.clientHeight || 560;
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h);
    };
    window.addEventListener('resize', handleResize);
    const resizeObserver = new ResizeObserver(handleResize);
    resizeObserver.observe(container);

    return () => {
      cancelAnimationFrame(frameId);
      clearTimeout(frameId);
      window.removeEventListener('resize', handleResize);
      resizeObserver.disconnect();
      renderer.domElement.removeEventListener('webglcontextlost', handleContextLost);
      renderer.domElement.removeEventListener('webglcontextrestored', handleContextRestored);
      controls.dispose();
      envTex.dispose();
      for (const res of disposableResources) {
        res.dispose();
      }
      renderer.dispose();
      if (renderer.domElement.parentNode === container) {
        container.removeChild(renderer.domElement);
      }
    };
  }, []);

  useEffect(() => {
    if (rebuildHeroineRef.current) {
      rebuildHeroineRef.current(config);
    }
  }, [
    config.skinTone,
    config.hairColor,
    config.eyeColor,
    config.hairStyle,
    config.armorTheme,
  ]);

  const poseOptions: Array<{ id: PreviewPose; label: string }> = [
    { id: 'idle', label: 'وقفة قتالية' },
    { id: 'run', label: 'جري واستكشاف' },
    { id: 'attack', label: 'ضربة السيف' },
    { id: 'skill', label: 'المهارة السحرية' },
  ];

  return (
    <div className="relative w-full h-full min-h-[520px] bg-[#0f1623] overflow-hidden rounded-lg border border-slate-800">
      <div ref={mountRef} className="w-full h-full" />

      {contextLost && (
        <div className="absolute inset-0 flex items-center justify-center bg-[#0f1623] text-slate-300 text-sm">
          تم إيقاف سياق WebGL مؤقتاً — أعد تحديث الصفحة لمعاينة النموذج ثلاثي الأبعاد.
        </div>
      )}

      {/* Minimal Top-Right Spec Tag (no backdrop-blur over WebGL, no pulsating dots) */}
      <div className="pointer-events-none absolute top-4 right-4 z-10 flex items-center gap-2 rounded-md bg-[#0b0f17]/85 px-3 py-1.5 text-xs text-slate-300 border border-slate-700/70">
        <span>معاينة نموذج Godot ثلاثي الأبعاد</span>
        <span aria-hidden="true">·</span>
        <span>اسحب للتدوير</span>
      </div>

      {/* Collapsible Unified Bottom Control Dock */}
      <div
        className="absolute bottom-4 left-1/2 z-10 flex flex-col items-center transition-transform duration-200"
        style={{
          transform: `translate(-50%, ${dockCollapsed ? 'calc(100% - 34px)' : '0px'})`,
        }}
      >
        <button
          type="button"
          onClick={() => setDockCollapsed((v) => !v)}
          className="mb-1.5 rounded-t-md border border-b-0 border-slate-700 bg-[#0b0f17]/90 px-3 py-1 text-xs font-medium text-slate-300 hover:text-white whitespace-nowrap"
        >
          {dockCollapsed ? 'إظهار أدوات المعاينة' : 'إخفاء أدوات المعاينة'}
        </button>

        <div className="flex flex-wrap items-center justify-center gap-1.5 rounded-lg border border-slate-700/80 bg-[#0b0f17]/92 p-1.5 shadow-lg">
          {poseOptions.map((opt) => (
            <button
              key={opt.id}
              type="button"
              onClick={() => setPose(opt.id)}
              className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 ${
                pose === opt.id
                  ? 'bg-amber-500 text-slate-950 font-semibold'
                  : 'text-slate-300 hover:bg-slate-800 hover:text-white'
              }`}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
};
