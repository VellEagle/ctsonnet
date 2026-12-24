package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.ai.CourseSurvey;
import com.velleagle.ctsonnet.ai.Gate;
import com.velleagle.ctsonnet.ai.RouteList;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** サーバー → クライアント: 見つかったルート。 */
public record RoutesPacket(RouteList routes) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(routes.course(), 256);
        writeGate(buf, routes.start());
        CourseSurvey.RoadMap map = routes.map();
        buf.writeInt(map.x());
        buf.writeInt(map.z());
        buf.writeVarInt(map.width());
        buf.writeVarInt(map.height());
        buf.writeVarInt(map.cell());
        buf.writeByteArray(map.road());
        buf.writeVarInt(routes.options().size());
        for (RouteList.Option option : routes.options()) {
            buf.writeVarInt(option.length());
            buf.writeVarInt(option.line().length);
            for (float v : option.line()) {
                buf.writeFloat(v);
            }
            writeGates(buf, option.gates());
        }
    }

    public static RoutesPacket decode(FriendlyByteBuf buf) {
        String course = buf.readUtf(256);
        Gate start = readGate(buf);
        CourseSurvey.RoadMap map = new CourseSurvey.RoadMap(buf.readInt(), buf.readInt(), buf.readVarInt(),
                buf.readVarInt(), buf.readVarInt(), buf.readByteArray());
        int count = buf.readVarInt();
        List<RouteList.Option> options = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int length = buf.readVarInt();
            float[] line = new float[buf.readVarInt()];
            for (int k = 0; k < line.length; k++) {
                line[k] = buf.readFloat();
            }
            options.add(new RouteList.Option(length, line, readGates(buf)));
        }
        return new RoutesPacket(new RouteList(course, start, map, options));
    }

    static void writeGates(FriendlyByteBuf buf, List<Gate> gates) {
        buf.writeVarInt(gates.size());
        for (Gate gate : gates) {
            writeGate(buf, gate);
        }
    }

    static List<Gate> readGates(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<Gate> gates = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            gates.add(readGate(buf));
        }
        return gates;
    }

    private static void writeGate(FriendlyByteBuf buf, Gate gate) {
        buf.writeDouble(gate.ax());
        buf.writeDouble(gate.az());
        buf.writeDouble(gate.bx());
        buf.writeDouble(gate.bz());
        buf.writeDouble(gate.y());
        buf.writeDouble(gate.forwardX());
        buf.writeDouble(gate.forwardZ());
    }

    private static Gate readGate(FriendlyByteBuf buf) {
        return new Gate(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble());
    }
}
