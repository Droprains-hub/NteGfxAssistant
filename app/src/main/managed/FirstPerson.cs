using System;
using System.Reflection;

namespace NteGfx
{
    public static partial class LoginRoles
    {
        static FirstPersonCamera camera;
        static bool cameraUnavailable;
        static int cameraErrors;

        public static void ReleaseFirstPerson()
        {
            try { if (camera != null) camera.Release(); }
            catch (Exception error) { Log("Camera restore skipped: " + error.GetBaseException().Message); }
        }

        // Called while the ordinary camera's desired position is still a temporary
        // vector. The game resolves collisions, applies rotation and updates input.
        public static void UpdateFirstPerson()
        {
            if (cameraUnavailable) return;
            try
            {
                if (camera == null) camera = new FirstPersonCamera(FindAssembly("Aki.Game"));
                camera.Update();
                cameraErrors = 0;
            }
            catch (Exception error)
            {
                ReleaseFirstPerson();
                if (++cameraErrors == 1) Log("Camera skipped: " + error.GetBaseException().Message);
                if (cameraErrors >= 3) cameraUnavailable = true;
            }
        }

        sealed class FirstPersonCamera
        {
            readonly PropertyInfo instance, mainModel, mode, fight, logic, actor, origin, up, height;
            readonly FieldInfo valid, character, forward, target, player, x, y, z;
            readonly MethodInfo photo;
            readonly PropertyInfo rendering, nativeMask, bodyForward;
            readonly MethodInfo headsOnly, allParts;
            WeakReference masked;
            int frames;

            public FirstPersonCamera(Assembly game)
            {
                const string ns = "CSharpScript.Game.Camera.";
                var controller = game.GetType(ns + "CameraController", true);
                instance = controller.GetProperty("Instance", Members);
                mainModel = controller.GetProperty("MainModel", Members);
                mode = mainModel.PropertyType.GetProperty("CameraMode", Members);
                fight = mainModel.PropertyType.GetProperty("FightCamera", Members);
                logic = fight.PropertyType.GetProperty("LogicComponent", Members);
                var component = logic.PropertyType;
                valid = component.GetField("IsCharacterValid", Members);
                character = component.GetField("Character", Members);
                target = component.GetField("TempDesireLocation", Members);
                player = component.GetField("PlayerLocation", Members);
                forward = component.GetField("CameraForward", Members);
                photo = component.GetMethod("IsInPhotoCamera", Members);
                actor = character.FieldType.GetProperty("CharacterActorComponent", Members);
                rendering = character.FieldType.GetProperty("CharRenderingComponent", Members);
                nativeMask = mainModel.PropertyType.GetProperty("LogicHideHeadEnabled", Members);
                headsOnly = rendering.PropertyType.GetMethod("SetDitherApplyHeadsOnly", Members);
                allParts = rendering.PropertyType.GetMethod("SetDitherApplyAll", Members);
                origin = actor.PropertyType.GetProperty("ActorLocationProxy", Members);
                var body = game.GetType("BaseActorComponent", true);
                up = body.GetProperty("ActorUpProxy", Members);
                bodyForward = body.GetProperty("ActorForwardProxy", Members);
                height = body.GetProperty("HalfHeight", Members);
                x = target.FieldType.GetField("X", Members);
                y = target.FieldType.GetField("Y", Members);
                z = target.FieldType.GetField("Z", Members);
            }

            struct Point
            {
                public double X, Y, Z;
                public double LengthSquared { get { return X*X + Y*Y + Z*Z; } }
                public Point Add(Point v, double scale)
                {
                    return new Point { X=X+v.X*scale, Y=Y+v.Y*scale, Z=Z+v.Z*scale };
                }
            }

            Point Read(object v)
            {
                return new Point { X=(double)x.GetValue(v), Y=(double)y.GetValue(v), Z=(double)z.GetValue(v) };
            }

            public void Release()
            {
                if (masked == null) return;
                var previous = masked.Target;
                masked = null;
                var owner = instance.GetValue(null, null);
                var model = owner == null ? null : mainModel.GetValue(owner, null);
                if (previous == null || model == null || (bool)nativeMask.GetValue(model, null)) return;
                var view = fight.GetValue(model, null);
                var follow = view == null ? null : logic.GetValue(view, null);
                if (follow == null || !(bool)valid.GetValue(follow)) return;
                var role = character.GetValue(follow);
                if (role != null && ReferenceEquals(previous, rendering.GetValue(role, null)))
                    allParts.Invoke(previous, null);
            }

            public void Update()
            {
                var before = frames;
                UpdateView();
                if (frames == before) Release();
            }

            void UpdateView()
            {
                // Never retain game objects across character swaps or world travel.
                var owner = instance.GetValue(null, null);
                if (owner == null) return;
                var model = mainModel.GetValue(owner, null);
                if (model == null) return;
                var active = mode.GetValue(model, null);
                if (active == null || Convert.ToInt32(active) != 0) return;
                var view = fight.GetValue(model, null);
                if (view == null) return;
                var follow = logic.GetValue(view, null);
                if (follow == null || !(bool)valid.GetValue(follow) || (bool)photo.Invoke(follow, null)) return;
                var role = character.GetValue(follow);
                if (role == null) return;
                var body = actor.GetValue(role, null);
                if (body == null) return;
                var h = (float)height.GetValue(body, null);
                if (!(h >= 30 && h <= 200)) return;
                var center = Read(origin.GetValue(body, null));
                var vertical = Read(up.GetValue(body, null));
                var direction = Read(forward.GetValue(follow));
                var pivot = Read(player.GetValue(follow));
                if (!(vertical.LengthSquared > .9 && vertical.LengthSquared < 1.1 &&
                      direction.LengthSquared > .9 && direction.LengthSquared < 1.1)) return;
                // Follow local gravity and capsule height, without inheriting head
                // animation or roll. Keep the lens ahead of hair and face geometry.
                var pitch = (vertical.X*direction.X + vertical.Y*direction.Y + vertical.Z*direction.Z) / vertical.LengthSquared;
                var horizontal = direction.Add(vertical, -pitch);
                // At steep pitch the projected direction approaches zero. Preserve
                // eye clearance even at the game's lower rotation limit.
                if (horizontal.LengthSquared < .000001)
                    horizontal = Read(bodyForward.GetValue(body, null));
                var length = Math.Sqrt(horizontal.LengthSquared);
                if (!(length > .0001)) return;
                var down = Math.Min(1, Math.Max(0, (-pitch - .45) / .55));
                down *= down * (3 - 2 * down);
                // Keep the upper body in view, with extra clearance when looking down.
                const double forwardOffsetCm = 14;
                var eye = center.Add(vertical, h * (.84 + .09 * down))
                                .Add(horizontal, (forwardOffsetCm + 4 * down) / length);
                var distance = eye.Add(pivot, -1).LengthSquared;
                if (!(distance >= 0 && distance < 250 * 250)) return;
                var dest = target.GetValue(follow);
                if (dest == null) return;
                // Limit the engine's own near-camera fade to the head and hair.
                // Never undo a mask owned by a quest or an in-game transition.
                if ((bool)nativeMask.GetValue(model, null)) masked = null;
                else
                {
                    var mesh = rendering.GetValue(role, null);
                    if (mesh != null && (masked == null || !ReferenceEquals(masked.Target, mesh)))
                    {
                        headsOnly.Invoke(mesh, null);
                        masked = new WeakReference(mesh);
                        Log("First-person body visible");
                    }
                }
                x.SetValue(dest, eye.X);
                y.SetValue(dest, eye.Y);
                z.SetValue(dest, eye.Z);
                if (++frames == 1 || frames == 180)
                    Log("First-person view frame " + frames + ", half height " + h + ", pivot distance " + Math.Sqrt(distance));
            }
        }
    }
}
